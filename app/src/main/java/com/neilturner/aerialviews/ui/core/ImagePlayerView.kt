package com.neilturner.aerialviews.ui.core

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.util.AttributeSet
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatImageView
import coil3.ImageLoader
import coil3.asDrawable
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import com.hierynomus.protocol.transport.TransportException
import com.hierynomus.smbj.common.SMBRuntimeException
import com.neilturner.aerialviews.models.enums.AerialMediaSource
import com.neilturner.aerialviews.models.enums.AspectRatio
import com.neilturner.aerialviews.models.enums.PhotoScale
import com.neilturner.aerialviews.models.enums.ProgressBarLocation
import com.neilturner.aerialviews.models.enums.ProgressBarType
import com.neilturner.aerialviews.models.prefs.GeneralPrefs
import com.neilturner.aerialviews.models.videos.AerialMedia
import com.neilturner.aerialviews.providers.immich.FaceCropPreview
import com.neilturner.aerialviews.providers.immich.ImmichFaceBox
import com.neilturner.aerialviews.providers.immich.ImmichFaceCropSource
import com.neilturner.aerialviews.providers.immich.faceCropPreview
import com.neilturner.aerialviews.services.InputStreamFetcher
import com.neilturner.aerialviews.ui.controls.ProgressBarEvent
import com.neilturner.aerialviews.ui.controls.ProgressState
import com.neilturner.aerialviews.ui.core.ImagePlayerHelper.buildGifDecoder
import com.neilturner.aerialviews.ui.core.ImagePlayerHelper.buildOkHttpClient
import com.neilturner.aerialviews.ui.helpers.BitmapHelper
import com.neilturner.aerialviews.utils.FirebaseHelper
import com.neilturner.aerialviews.utils.filename
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.kosert.flowbus.GlobalBus
import timber.log.Timber
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.PushbackInputStream
import kotlin.time.Duration.Companion.milliseconds

class ImagePlayerView : FrameLayout {
    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)
    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr)

    private var listener: OnImagePlayerEventListener? = null
    private var finishedRunnable = Runnable { listener?.onImageFinished() }
    private var errorRunnable = Runnable { listener?.onImageError() }

    private val ioJob = SupervisorJob()
    private val mainJob = SupervisorJob()
    private val ioScope = CoroutineScope(Dispatchers.IO + ioJob)
    private val mainScope = CoroutineScope(Dispatchers.Main + mainJob)

    private data class CompanionPhoto(
        val source: AerialMediaSource,
        val drawable: Drawable,
        val preview: FaceCropPreview?,
        val preparedFaces: List<ImmichFaceBox>? = null,
    )

    private val faceSource = ImmichFaceCropSource()
    private var primaryFaces: Deferred<List<ImmichFaceBox>>? = null

    private data class CollagePreparation(
        val worker: Deferred<Unit>,
        val ready: MutableList<IndexedValue<CompanionPhoto>>,
        val setting: String,
    )

    private var companionLoad: CollagePreparation? = null
    private var companionJob: Job? = null

    @Volatile
    private var imageGeneration = 0L

    private fun cancelCompanion() {
        primaryFaces?.cancel()
        primaryFaces = null
        companionJob?.cancel()
        companionLoad?.worker?.cancel()
        companionJob = null
        companionLoad = null
    }

    private var pairMotion = PortraitPairMotion.OFF
    private var motionAnimator: ValueAnimator? = null
    private var reversePairMotion = false

    private fun stopPairMotion() {
        motionAnimator?.cancel()
        motionAnimator = null
        pairMotion = PortraitPairMotion.OFF
    }

    private fun startPairMotion(durationMs: Long) {
        val effect = pairMotion
        if (effect == PortraitPairMotion.OFF || durationMs <= 0) return
        val fill = GeneralPrefs.photoPortraitPairFill
        reversePairMotion = !reversePairMotion
        val reverse = reversePairMotion
        motionAnimator?.cancel()
        motionAnimator =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = durationMs
                addUpdateListener {
                    val progress = it.animatedFraction
                    if (foregroundContainer.count > 2) {
                        foregroundImageView.motionZoom(PortraitPairMotion.PUSH.zoom(progress, fill, false))
                    } else {
                        foregroundImageView.motionZoom(effect.zoom(progress, fill, reverse))
                        photoViews[1].motionZoom(effect.zoom(progress, fill, !reverse))
                    }
                }
                start()
            }
    }

    private var pausedTimestamp: Long = 0
    private var totalDuration: Long = 0
    private var remainingDuration: Long = 0

    /**
     * Two-token sync gate: ensures [runSetupFinishedRunnable] fires only after *both*
     * the foreground image load (Coil onSuccess) and the background blur (potentially
     * async on pre-S devices) have completed for the same image request.
     *
     * - [backgroundReadyToken] is set by [markBackgroundReady] when [BackgroundBlurHelper]
     *   reports its background job is done.
     * - [pendingSetupToken] is set by [setupFinishedRunnable] when the foreground load
     *   finishes but the background isn't ready yet.
     * - [runSetupFinishedRunnable] fires when both tokens agree on the same value.
     */
    private var backgroundReadyToken: Long = -1
    private var pendingSetupToken: Long = -1

    private val photoViews = List(5) { PortraitCropImageView(context).apply { cropToPadding = true } }
    private val foregroundImageView = photoViews.first()
    private val foregroundContainer =
        CollageImageLayout(context, photoViews).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
    private val backgroundImageView =
        AppCompatImageView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = GONE
        }
    private val progressBar =
        GeneralPrefs.progressBarLocation != ProgressBarLocation.DISABLED &&
            GeneralPrefs.progressBarType != ProgressBarType.VIDEOS

    private val blurHelper =
        BackgroundBlurHelper(
            backgroundImageView = backgroundImageView,
            ioScope = ioScope,
            mainScope = mainScope,
            resolveTargetSize = ::resolveTargetSize,
            onReady = ::markBackgroundReady,
        )

    init {
        addView(backgroundImageView)
        addView(foregroundContainer)
    }

    fun release() {
        stopPairMotion()
        imageGeneration++
        cancelCompanion()
        ioJob.cancel()
        mainJob.cancel()
        removeCallbacks(finishedRunnable)
        removeCallbacks(errorRunnable)
        listener = null
    }

    private val imageLoader =
        ImageLoader
            .Builder(context)
            // Don't use caching at all
            // Might add options for this in future?
            .memoryCache(null)
            .diskCache(null)
            // .logger(logger)
            .components {
                add(OkHttpNetworkFetcherFactory(buildOkHttpClient()))
                add(InputStreamFetcher.Factory())
                add(buildGifDecoder())
            }.build()

    internal fun setImage(
        media: AerialMedia,
        warmed: List<MixedPhoto> = emptyList(),
    ) {
        val generation = ++imageGeneration
        cancelCompanion()
        val (targetWidth, targetHeight) = resolveTargetSize()
        val candidates =
            if (GeneralPrefs.photoPortraitSideBySide && targetWidth > targetHeight &&
                !media.uri.filename.endsWith(".gif", ignoreCase = true)
            ) {
                listener?.portraitCompanionCandidates().orEmpty().take(MAX_PORTRAIT_COMPANION_ATTEMPTS)
            } else {
                emptyList()
            }
        // Start decoding ahead of the reveal, in parallel with the primary image.
        if (candidates.isNotEmpty()) {
            val setting = GeneralPrefs.photoCollageSize
            val count = if (setting == "auto") 5 else (setting.toIntOrNull() ?: 2).coerceIn(2, 5)
            val warmByUri = warmed.associateBy { it.media.uri }
            val ready =
                candidates
                    .mapNotNull { candidate ->
                        val photo = warmByUri[candidate.value.uri] ?: return@mapNotNull null
                        if (count == 2 && !isPortraitStill(photo.media, photo.drawable, targetWidth, targetHeight)) return@mapNotNull null
                        IndexedValue(candidate.index, CompanionPhoto(photo.media.source, photo.drawable, null, photo.faces))
                    }.take(count - 1)
                    .toMutableList()
            val worker =
                ioScope.async {
                    withTimeoutOrNull(COMPANION_PREFETCH_MS) {
                        for (candidate in candidates) {
                            if (synchronized(ready) { ready.size } >= count - 1) break
                            if (candidate.value.uri in warmByUri) continue
                            val item = candidate.value
                            val photo = loadCompanionDrawable(item, smartPreview(item), targetWidth, targetHeight) ?: continue
                            if (shouldSkipBlurBackground(item, photo.drawable)) continue
                            if (count == 2 && !isPortraitStill(item, photo.drawable, targetWidth, targetHeight)) continue
                            if (photo.drawable.intrinsicWidth <= 0 || photo.drawable.intrinsicHeight <= 0) continue
                            synchronized(ready) { ready.add(IndexedValue(candidate.index, photo)) }
                            if (synchronized(ready) { ready.size } >= count - 1) break
                        }
                    }
                    Unit
                }
            companionLoad = CollagePreparation(worker, ready, setting)
        }
        val preview = smartPreview(media)
        if (preview != null) {
            primaryFaces = ioScope.async { faceSource.load(preview) }
        }
        ioScope.launch {
            val smartStream = preview?.let { ImagePlayerHelper.streamFromMedia(context, it.media) }
            if (smartStream != null) {
                loadImage(media, smartStream, generation, usingFacePreview = true)
                return@launch
            }
            val baseStream = ImagePlayerHelper.streamFromMedia(context, media)
            if (baseStream == null) {
                loadImage(media, stripCredentialsForCoil(media), generation)
                return@launch
            }

            if (
                (media.source == AerialMediaSource.IMMICH) ||
                (media.source == AerialMediaSource.NCMEMORIES)
            ) {
                loadImage(media, baseStream, generation)
                return@launch
            }

            val totalStartTime = System.currentTimeMillis()
            val stream =
                PushbackInputStream(
                    BufferedInputStream(baseStream, STREAM_BUFFER_SIZE),
                    BitmapHelper.HEADER_BUFFER_SIZE,
                )

            try {
                val headerBytes = ByteArray(BitmapHelper.HEADER_BUFFER_SIZE)
                val headerLength = readUpTo(stream, headerBytes, headerBytes.size)
                if (headerLength <= 0) {
                    stream.close()
                    loadImage(media, stripCredentialsForCoil(media), generation)
                    return@launch
                }
                stream.unread(headerBytes, 0, headerLength)

                val exifMetadata = BitmapHelper.extractExifMetadataFromHeader(headerBytes, headerLength)

                if (media.source != AerialMediaSource.IMMICH) {
                    media.metadata.exif.date = exifMetadata.date
                    media.metadata.exif.offset = exifMetadata.offset
                    media.metadata.exif.latitude = exifMetadata.latitude
                    media.metadata.exif.longitude = exifMetadata.longitude
                    media.metadata.exif.description = exifMetadata.description
                }

                Timber.d(
                    "ImagePlayerView: Extracted EXIF in ${System.currentTimeMillis() - totalStartTime}ms...",
                )

                loadImage(media, stream, generation)
            } catch (e: TransportException) {
                Timber.e(e, "SMB transport dropped while reading image header")
                stream.close()
                if (generation == imageGeneration) onPlayerError()
            } catch (e: SMBRuntimeException) {
                Timber.e(e, "SMB runtime error while reading image header")
                stream.close()
                if (generation == imageGeneration) onPlayerError()
            } catch (e: Exception) {
                Timber.e(e, "Unexpected error reading image stream")
                stream.close()
                if (generation == imageGeneration) onPlayerError()
            }
        }
    }

    private fun loadImage(
        media: AerialMedia,
        data: Any?,
        generation: Long,
        usingFacePreview: Boolean = false,
    ) {
        if (generation != imageGeneration) {
            (data as? InputStream)?.let { runCatching { it.close() } }
            return
        }
        // Errors from the actual async network/disk load are delivered via onError, not here.
        try {
            val (targetWidth, targetHeight) = resolveTargetSize()
            val request =
                ImageRequest
                    .Builder(context)
                    .data(data)
                    .size(targetWidth, targetHeight)
                    // The pre-S blurred background is a CPU bitmap operation. Coil hardware
                    // bitmaps cannot be drawn into the software canvas used by Drawable.toBitmap().
                    .allowHardware(false)
                    .target(
                        onStart = {
                            // resetImageTransforms()
                        },
                        onSuccess = success@{ image ->
                            if (generation != imageGeneration) return@success
                            val drawable = image.asDrawable(resources)
                            val pending = companionLoad
                            if (pending != null && isPortraitStill(media, drawable, targetWidth, targetHeight)) {
                                companionJob =
                                    mainScope.launch {
                                        val alreadyReady = synchronized(pending.ready) { pending.ready.isNotEmpty() }
                                        if (alreadyReady) {
                                            pending.worker.cancel()
                                        } else if (pending.setting == "auto") {
                                            withTimeoutOrNull(1_650) { pending.worker.join() }
                                            pending.worker.cancel()
                                        } else {
                                            awaitPortraitCompanion(pending.worker)
                                        }
                                        if (generation != imageGeneration) return@launch
                                        val prepared = synchronized(pending.ready) { pending.ready.toList() }
                                        val aspects = listOf(drawable) + prepared.map { it.value.drawable }
                                        val selected =
                                            selectCollage(
                                                aspects.map { it.intrinsicWidth.toFloat() / it.intrinsicHeight },
                                                targetWidth.toFloat() / targetHeight,
                                                pending.setting,
                                            ).drop(1).map { prepared[it - 1] }
                                        val primary = primaryFaces
                                        val firstFaces = primary.takeIf { usingFacePreview }
                                        val others =
                                            selected.map { photo ->
                                                photo.value.preview?.let { preview -> ioScope.async { faceSource.load(preview) } }
                                            }
                                        val faces =
                                            try {
                                                withTimeoutOrNull(FACE_REVEAL_DEADLINE_MS) {
                                                    (listOf(firstFaces) + others).filterNotNull().joinAll()
                                                }
                                                listOf(firstFaces.readyFaces()) +
                                                    selected.mapIndexed { index, photo ->
                                                        photo.value.preparedFaces ?: others[index].readyFaces()
                                                    }
                                            } finally {
                                                primary?.cancel()
                                                others.forEach { it?.cancel() }
                                            }
                                        if (generation != imageGeneration) return@launch
                                        selected.forEach { listener?.onPortraitCompanionShown(it.index) }
                                        showImage(
                                            media,
                                            drawable,
                                            selected.map { it.value.drawable },
                                            faces,
                                            selected.map { it.value.source },
                                        )
                                    }
                            } else {
                                pending?.worker?.cancel()
                                val first = primaryFaces
                                if (first == null || !usingFacePreview) {
                                    first?.cancel()
                                    showImage(media, drawable)
                                } else {
                                    companionJob =
                                        mainScope.launch {
                                            try {
                                                withTimeoutOrNull(FACE_REVEAL_DEADLINE_MS) { first.join() }
                                                if (generation ==
                                                    imageGeneration
                                                ) {
                                                    showImage(media, drawable, faces = listOf(first.readyFaces()))
                                                }
                                            } finally {
                                                first.cancel()
                                            }
                                        }
                                }
                            }
                        },
                    ).listener(
                        onError = { _, result ->
                            if (generation == imageGeneration) {
                                cancelCompanion()
                                handleImageError(result.throwable)
                            }
                        },
                    ).build()
            imageLoader.enqueue(request)
        } catch (ex: Exception) {
            Timber.e(ex, "Exception while trying to load image: ${ex.message}")

            if (data is InputStream) {
                try {
                    data.close()
                } catch (_: Exception) {
                    // ignore
                }
            }

            if (generation == imageGeneration) onPlayerError()
        }
    }

    private fun readUpTo(
        stream: InputStream,
        buffer: ByteArray,
        maxBytes: Int,
    ): Int {
        var total = 0
        val limit = minOf(maxBytes, buffer.size)
        while (total < limit) {
            val read = stream.read(buffer, total, limit - total)
            if (read <= 0) break
            total += read
        }
        return total
    }

    private fun showImage(
        media: AerialMedia,
        drawable: Drawable,
        companions: List<Drawable> = emptyList(),
        faces: List<List<ImmichFaceBox>> = emptyList(),
        companionSources: List<AerialMediaSource> = emptyList(),
    ) {
        stopPairMotion()
        if (media.source == AerialMediaSource.IMMICH && drawable.intrinsicWidth < drawable.intrinsicHeight) {
            Timber.i("Immich portrait photo layout: %d companions", companions.size)
        }
        if (companions.isNotEmpty() && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled())) {
            pairMotion = PortraitPairMotion.fromPreference(GeneralPrefs.photoPortraitPairMotion)
        }
        val useBlur = companions.size < 2 && (!GeneralPrefs.photoPortraitPairFill || companions.isEmpty())
        blurHelper.update(drawable.takeIf { useBlur && shouldShowBlurBackground(media, it, companions.isNotEmpty()) })
        setForegroundDrawable(drawable, companions)
        setScaleMode(drawable.intrinsicWidth, drawable.intrinsicHeight, companions.size + 1, faces, listOf(media.source) + companionSources)
        setupFinishedRunnable()
    }

    private suspend fun Deferred<List<ImmichFaceBox>>?.readyFaces(): List<ImmichFaceBox> =
        if (this != null && isCompleted && !isCancelled) await() else emptyList()

    private fun protectImmichPhoto(source: AerialMediaSource?): Boolean =
        source == AerialMediaSource.IMMICH && GeneralPrefs.photoPortraitPairSmartCrop

    internal data class MixedPhoto(
        val index: Int,
        val media: AerialMedia,
        val drawable: Drawable,
        val faces: List<ImmichFaceBox>,
    )

    internal suspend fun prepareMixedPhoto(candidate: IndexedValue<AerialMedia>): MixedPhoto? =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            val media = candidate.value
            val (w, h) = resolveTargetSize()
            val photo = loadCompanionDrawable(media, smartPreview(media), w, h) ?: return@withContext null
            if (shouldSkipBlurBackground(media, photo.drawable)) return@withContext null
            val faces = photo.preview?.let { withTimeoutOrNull(400) { faceSource.load(it) } }.orEmpty()
            MixedPhoto(candidate.index, media, photo.drawable, faces)
        }

    internal fun frameMixedPhoto(
        view: PortraitCropImageView,
        photo: MixedPhoto,
    ) {
        val scale = if (GeneralPrefs.photoPortraitPairFill) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        view.setImageDrawable(photo.drawable)
        view.frame(scale, photo.faces, false, protectImmichPhoto(photo.media.source))
    }

    private fun smartPreview(media: AerialMedia): FaceCropPreview? = if (protectImmichPhoto(media.source)) faceCropPreview(media) else null

    private suspend fun loadCompanionDrawable(
        media: AerialMedia,
        preview: FaceCropPreview?,
        targetWidth: Int,
        targetHeight: Int,
    ): CompanionPhoto? =
        try {
            val smartStream = preview?.let { ImagePlayerHelper.streamFromMedia(context, it.media) }
            (smartStream ?: ImagePlayerHelper.streamFromMedia(context, media)).use { stream ->
                val request =
                    ImageRequest
                        .Builder(context)
                        .data(stream ?: stripCredentialsForCoil(media))
                        .size((targetWidth / 2).coerceAtLeast(1), targetHeight)
                        .allowHardware(false)
                        .build()
                (imageLoader.execute(request) as? SuccessResult)?.image?.asDrawable(resources)?.let { drawable ->
                    CompanionPhoto(media.source, drawable, preview.takeIf { smartStream != null })
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "Unable to load optional portrait companion")
            null
        }

    private fun setForegroundDrawable(
        drawable: Drawable?,
        companions: List<Drawable> = emptyList(),
    ) {
        (foregroundImageView.drawable as? Animatable)?.stop()
        if (drawable == null) foregroundImageView.clearBackdrop()
        foregroundImageView.setImageDrawable(drawable)
        (drawable as? Animatable)?.start()

        foregroundContainer.count = companions.size + 1
        foregroundContainer.aspects = (listOfNotNull(drawable) + companions).map { it.intrinsicWidth.toFloat() / it.intrinsicHeight }
        photoViews.drop(1).forEachIndexed { i, view ->
            if (i >= companions.size) view.clearBackdrop()
            view.setImageDrawable(companions.getOrNull(i))
            view.visibility = if (i < companions.size) VISIBLE else GONE
        }
    }

    private fun shouldSkipBlurBackground(
        media: AerialMedia,
        drawable: Drawable,
    ): Boolean = media.uri.filename.endsWith(".gif", ignoreCase = true) || drawable is Animatable

    private fun isPortraitStill(
        media: AerialMedia,
        drawable: Drawable,
        containerWidth: Int,
        containerHeight: Int,
    ): Boolean {
        if (shouldSkipBlurBackground(media, drawable)) {
            return false
        }
        return containerWidth > containerHeight &&
            AspectRatio.fromDimensions(drawable.intrinsicWidth, drawable.intrinsicHeight) == AspectRatio.PORTRAIT
    }

    private fun shouldShowBlurBackground(
        media: AerialMedia,
        drawable: Drawable,
        sideBySide: Boolean,
    ): Boolean {
        if (shouldSkipBlurBackground(media, drawable)) {
            return false
        }

        val imageWidth = drawable.intrinsicWidth
        val imageHeight = drawable.intrinsicHeight
        if (imageWidth <= 0 || imageHeight <= 0) {
            return false
        }

        val (targetWidth, containerHeight) = resolveTargetSize()
        // Side by side, each copy of the photo only gets half of the width
        val containerWidth = if (sideBySide) targetWidth / 2 else targetWidth
        if (containerWidth <= 0 || containerHeight <= 0) {
            return false
        }

        val scale =
            minOf(
                containerWidth.toFloat() / imageWidth.toFloat(),
                containerHeight.toFloat() / imageHeight.toFloat(),
            )
        val displayedWidth = imageWidth * scale
        val displayedHeight = imageHeight * scale
        val epsilon = 0.5f

        return displayedWidth < containerWidth - epsilon || displayedHeight < containerHeight - epsilon
    }

    private fun stripCredentialsForCoil(media: AerialMedia): Uri {
        if (media.source != AerialMediaSource.WEBDAV) {
            return media.uri
        }
        return ImagePlayerHelper.stripUserinfoFromUri(media.uri)
    }

    companion object {
        private const val STREAM_BUFFER_SIZE = 64 * 1024 // 64KB - helps reduce network round-trips
        private const val MAX_PORTRAIT_COMPANION_ATTEMPTS = 6
        private const val COMPANION_PREFETCH_MS = 1500L
        private const val FACE_REVEAL_DEADLINE_MS = 180L
    }

    private fun resolveTargetSize(): Pair<Int, Int> {
        val width = if (this.width > 0) this.width else resources.displayMetrics.widthPixels
        val height = if (this.height > 0) this.height else resources.displayMetrics.heightPixels
        return Pair(width, height)
    }

    private fun handleImageError(throwable: Throwable) {
        Timber.e(throwable, "Exception while loading image: ${throwable.message}")
        FirebaseHelper.crashlyticsException(throwable)

        onPlayerError()
    }

    fun stop() {
        stopPairMotion()
        imageGeneration++
        removeCallbacks(finishedRunnable)
        removeCallbacks(errorRunnable)
        cancelCompanion()
        setForegroundDrawable(null)
        pausedTimestamp = 0
        remainingDuration = 0
        blurHelper.cancel()
    }

    fun pauseTimer() {
        motionAnimator?.pause()
        pausedTimestamp = System.currentTimeMillis()
        removeCallbacks(finishedRunnable)
    }

    fun resumeTimer(pauseDuration: Long) {
        if (pausedTimestamp > 0) {
            remainingDuration = maxOf(0, remainingDuration - pauseDuration)
            if (remainingDuration > 0) {
                motionAnimator?.resume()
                postDelayed(finishedRunnable, remainingDuration)
            } else {
                // If time has expired, finish immediately
                listener?.onImageFinished()
            }
            pausedTimestamp = 0
        }
    }

    private fun setScaleMode(
        width: Int,
        height: Int,
        count: Int,
        faces: List<List<ImmichFaceBox>>,
        sources: List<AerialMediaSource>,
    ) {
        val scaleType =
            when {
                count == 1 -> resolveForegroundScaleType(width, height)
                GeneralPrefs.photoPortraitPairFill -> ImageView.ScaleType.CENTER_CROP
                else -> ImageView.ScaleType.FIT_CENTER
            }
        photoViews.take(count).forEachIndexed { i, view ->
            val animate = pairMotion != PortraitPairMotion.OFF && (count == 2 || i == 0)
            view.frame(scaleType, faces.getOrNull(i).orEmpty(), animate, protectImmichPhoto(sources.getOrNull(i)))
        }
    }

    private fun resolveForegroundScaleType(
        width: Int,
        height: Int,
    ): ImageView.ScaleType {
        val aspect = AspectRatio.fromDimensions(width, height)
        Timber.i("Aspect ratio: $aspect")
        return when (aspect) {
            AspectRatio.SQUARE, AspectRatio.PORTRAIT -> getScaleType(GeneralPrefs.photoScalePortrait)
            AspectRatio.LANDSCAPE -> getScaleType(GeneralPrefs.photoScaleLandscape)
        }
    }

    private fun getScaleType(scale: PhotoScale?): ImageView.ScaleType =
        try {
            ImageView.ScaleType.valueOf(scale.toString())
        } catch (e: Exception) {
            Timber.e(e)
            ImageView.ScaleType.valueOf(PhotoScale.CENTER_CROP.toString())
        }

    private fun setupFinishedRunnable() {
        removeCallbacks(finishedRunnable)
        val token = blurHelper.currentToken
        if (backgroundReadyToken == token) {
            runSetupFinishedRunnable()
        } else {
            pendingSetupToken = token
        }
    }

    private fun runSetupFinishedRunnable() {
        listener?.onImagePrepared()

        val duration = GeneralPrefs.slideshowSpeed.toLong() * 1000
        val fadeDuration = GeneralPrefs.mediaFadeOutDuration.toLong()
        val durationMinusFade = duration - fadeDuration

        startPairMotion(durationMinusFade)
        totalDuration = duration
        remainingDuration = durationMinusFade

        Timber.i("Delay: ${durationMinusFade.milliseconds}")
        if (progressBar) GlobalBus.post(ProgressBarEvent(ProgressState.START, 0, duration))
        postDelayed(finishedRunnable, durationMinusFade)
    }

    private fun markBackgroundReady(token: Long) {
        backgroundReadyToken = token
        if (pendingSetupToken == token) {
            pendingSetupToken = -1
            runSetupFinishedRunnable()
        }
    }

    private fun onPlayerError() {
        removeCallbacks(finishedRunnable)
        // Notify immediately; the single error backoff is applied by
        // ScreenController.handleError(). Delaying here too would double it.
        post(errorRunnable)
    }

    fun setOnPlayerListener(listener: ScreenController) {
        this.listener = listener
    }

    interface OnImagePlayerEventListener {
        fun onImageFinished()

        fun onImageError()

        fun onImagePrepared()

        fun portraitCompanionCandidates(): List<IndexedValue<AerialMedia>>

        fun onPortraitCompanionShown(index: Int)
    }
}
