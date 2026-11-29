package com.neilturner.aerialviews.providers.immich

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.neilturner.aerialviews.data.network.ServerConfig
import com.neilturner.aerialviews.data.network.SslHelper
import com.neilturner.aerialviews.data.network.UrlParser
import com.neilturner.aerialviews.models.enums.ImmichAuthType
import com.neilturner.aerialviews.models.prefs.ImmichMediaPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

/** One sequential download, up to four complete clips, private to this screensaver session. */
internal class ImmichVideoPreloader(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val directory = File(context.cacheDir, "$CACHE_PREFIX${UUID.randomUUID()}")

    private data class CachedVideo(
        val file: File,
        val backdrop: Bitmap?,
    )

    private val completed = linkedMapOf<Uri, CachedVideo>()
    private val attempted = mutableSetOf<Uri>()
    private var active: Pair<Uri, Deferred<File?>>? = null
    private val client by lazy {
        SslHelper()
            .createOkHttpClient(ServerConfig("", ImmichMediaPrefs.validateSsl))
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .callTimeout(300, TimeUnit.SECONDS)
            .build()
    }

    fun local(uri: Uri): File? = completed[uri]?.file?.takeIf(File::isFile)

    fun backdrop(uri: Uri): Bitmap? = completed[uri]?.backdrop

    fun unavailable(uri: Uri): Boolean = uri in attempted && !isPreparing(uri) && local(uri) == null

    fun prepare(
        uri: Uri,
        protectedUri: Uri? = null,
    ) {
        if (local(uri) != null || active?.second?.isActive == true || uri in attempted) return
        val origin = runCatching { UrlParser.parseServerUrl(ImmichMediaPrefs.url).toHttpUrlOrNull() }.getOrNull() ?: return
        val target = uri.toString().toHttpUrlOrNull() ?: return
        if (origin.scheme != target.scheme || origin.host != target.host || origin.port != target.port) return
        if (completed.size >= IMMICH_PRELOAD_CLIP_COUNT) {
            val oldest = completed.entries.firstOrNull { it.key != protectedUri } ?: return
            oldest.value.file.delete()
            completed.remove(oldest.key)
            attempted.remove(oldest.key)
        }
        attempted.add(uri)
        val request =
            Request
                .Builder()
                .url(target)
                .apply {
                    if (ImmichMediaPrefs.authType == ImmichAuthType.API_KEY) header("X-API-Key", ImmichMediaPrefs.apiKey.trim())
                }.build()
        active = uri to
            scope.async {
                val cached = withContext(Dispatchers.IO) { download(request)?.let { CachedVideo(it, makeBackdrop(it)) } }
                if (cached != null) {
                    completed[uri] = cached
                    Timber.i("Immich preload cache: %d clips", completed.size)
                }
                cached?.file
            }
    }

    fun isPreparing(uri: Uri): Boolean = active?.let { it.first == uri && it.second.isActive } == true

    suspend fun await(uri: Uri) {
        val task = active?.takeIf { it.first == uri }?.second ?: return
        if (task.isActive && withTimeoutOrNull(90_000) { task.join() } == null) task.cancel()
    }

    fun close() {
        val task = active?.second
        task?.cancel()
        // No partially written clip is ever returned to the player.
        task?.invokeOnCompletion { directory.deleteRecursively() }
        if (task == null) directory.deleteRecursively()
    }

    private fun makeBackdrop(file: File): Bitmap? {
        if (Build.VERSION.SDK_INT < 27) return null
        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                retriever.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 24, 24)
            } finally {
                retriever.release()
            }
        }.getOrNull()
    }

    private suspend fun download(request: Request): File? {
        val coroutine = kotlinx.coroutines.currentCoroutineContext()
        cleanOrphanedSessions(directory.parentFile)
        if (!directory.exists() && !directory.mkdir()) return null
        val file = File(directory, "${UUID.randomUUID()}.video")
        var ready = false
        try {
            client.newCall(request).execute().use { response ->
                if (response.code != 200) return null
                val length = response.body.contentLength()
                if (length !in 1..IMMICH_PRELOAD_CLIP_BYTES || directory.usableSpace < length + MIN_FREE_SPACE) return null
                response.body.byteStream().use { input ->
                    file.outputStream().use { output -> copyImmichVideo(input, output, length) { coroutine.ensureActive() } }
                }
                ready = true
                Timber.i("Immich preload ready: %d bytes", length)
                return file
            }
        } catch (e: CancellationException) {
            Timber.i("Immich preload canceled after %d bytes", file.length())
            throw e
        } catch (_: IOException) {
            Timber.i("Immich preload unavailable")
            return null
        } finally {
            if (!ready) file.delete()
        }
    }

    private companion object {
        const val CACHE_PREFIX = "immich-video-session-"
        private var cleaned = false

        @Synchronized
        fun cleanOrphanedSessions(root: File?) {
            if (cleaned) return
            root?.listFiles()?.filter { it.isDirectory && it.name.startsWith(CACHE_PREFIX) }?.forEach { it.deleteRecursively() }
            cleaned = true
        }

        const val MIN_FREE_SPACE = 512L * 1024 * 1024
    }
}

internal const val IMMICH_PRELOAD_CLIP_COUNT = 4
internal const val IMMICH_PRELOAD_CLIP_BYTES = 256L * 1024 * 1024

internal fun copyImmichVideo(
    input: InputStream,
    output: OutputStream,
    length: Long,
    checkActive: () -> Unit,
) {
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (total < length) {
        checkActive()
        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), length - total).toInt())
        if (read <= 0) throw IOException("Truncated preload")
        output.write(buffer, 0, read)
        total += read
    }
    checkActive()
}
