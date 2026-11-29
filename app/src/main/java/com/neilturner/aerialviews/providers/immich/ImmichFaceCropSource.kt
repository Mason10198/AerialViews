package com.neilturner.aerialviews.providers.immich

import androidx.core.net.toUri
import com.neilturner.aerialviews.data.network.JsonHelper.buildSerializer
import com.neilturner.aerialviews.data.network.ServerConfig
import com.neilturner.aerialviews.data.network.SslHelper
import com.neilturner.aerialviews.data.network.UrlParser
import com.neilturner.aerialviews.models.enums.AerialMediaSource
import com.neilturner.aerialviews.models.enums.ImmichAuthType
import com.neilturner.aerialviews.models.prefs.ImmichMediaPrefs
import com.neilturner.aerialviews.models.videos.AerialMedia
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query

@Serializable
internal data class ImmichFaceBox(
    val imageWidth: Int,
    val imageHeight: Int,
    val boundingBoxX1: Int,
    val boundingBoxY1: Int,
    val boundingBoxX2: Int,
    val boundingBoxY2: Int,
)

internal interface ImmichFaceApi {
    @GET("/api/faces")
    suspend fun faces(
        @Header("x-api-key") key: String,
        @Query("id") id: String,
    ): List<ImmichFaceBox>
}

internal data class FaceCropPreview(
    val media: AerialMedia,
    val assetId: String,
)

/** Only use Immich's upright preview, on the configured server, in the same edit space as the face boxes. */
internal fun faceCropPreview(media: AerialMedia): FaceCropPreview? {
    if (media.source != AerialMediaSource.IMMICH || ImmichMediaPrefs.authType != ImmichAuthType.API_KEY) return null
    val server = runCatching { UrlParser.parseServerUrl(ImmichMediaPrefs.url).toHttpUrlOrNull() }.getOrNull() ?: return null
    val url = media.uri.toString().toHttpUrlOrNull() ?: return null
    if (url.scheme != server.scheme || url.host != server.host || url.port != server.port) return null
    val parts = url.pathSegments
    if (parts.size != 4 || parts[0] != "api" || parts[1] != "assets" || parts[3] != "thumbnail") return null
    if (url.queryParameter("size") != "preview") return null
    val editedUrl = url.newBuilder().setQueryParameter("edited", "true").build()
    return FaceCropPreview(media.copy(uri = editedUrl.toString().toUri()), parts[2])
}

internal class ImmichFaceCropSource {
    private val server by lazy { UrlParser.parseServerUrl(ImmichMediaPrefs.url) }
    private val api by lazy {
        val client =
            SslHelper()
                .createOkHttpClient(ServerConfig(server, ImmichMediaPrefs.validateSsl))
                .newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
        Retrofit
            .Builder()
            .baseUrl(server)
            .client(client)
            .addConverterFactory(buildSerializer())
            .build()
            .create(ImmichFaceApi::class.java)
    }

    suspend fun load(preview: FaceCropPreview): List<ImmichFaceBox> =
        try {
            api.faces(ImmichMediaPrefs.apiKey.trim(), preview.assetId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
}
