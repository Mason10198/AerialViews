package com.neilturner.aerialviews.providers.immich

import com.neilturner.aerialviews.models.enums.ImmichImageType
import com.neilturner.aerialviews.models.enums.ImmichVideoType
import com.neilturner.aerialviews.models.prefs.ImmichMediaPrefs
import kotlinx.coroutines.CancellationException

internal enum class ImmichKeyStatus { VERIFIED, INVALID, UNVERIFIED, EMPTY }

internal data class ImmichKeyCheck(
    val status: ImmichKeyStatus,
    val permissions: Map<String, Boolean> = emptyMap(),
) {
    val hasMissingRequired: Boolean get() = permissions.any { (name, granted) -> name != "face.read" && !granted }
}

internal fun requiredImmichScopes(
    photos: Boolean,
    videos: Boolean,
    originalsForPhotos: Boolean,
    originalsForVideos: Boolean,
): Set<String> =
    buildSet {
        add("album.read")
        add("asset.read")
        if ((photos && !originalsForPhotos) || (videos && !originalsForVideos)) add("asset.view")
        if ((photos && originalsForPhotos) || (videos && originalsForVideos)) add("asset.download")
    }

internal suspend fun checkImmichKey(
    api: ImmichApi,
    key: String,
    required: Set<String>,
): ImmichKeyCheck {
    if (key.isBlank()) return ImmichKeyCheck(ImmichKeyStatus.EMPTY)
    return try {
        val response = api.getCurrentApiKey(key.trim())
        val permissions = response.body()?.permissions
        when {
            response.code() == 401 -> {
                ImmichKeyCheck(ImmichKeyStatus.INVALID)
            }

            !response.isSuccessful || permissions == null -> {
                ImmichKeyCheck(ImmichKeyStatus.UNVERIFIED)
            }

            else -> {
                ImmichKeyCheck(
                    ImmichKeyStatus.VERIFIED,
                    (required + "face.read").associateWith { it in permissions || "all" in permissions },
                )
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        ImmichKeyCheck(ImmichKeyStatus.UNVERIFIED)
    }
}

internal fun configuredImmichScopes(prefs: ImmichMediaPrefs): Set<String> =
    requiredImmichScopes(
        prefs.includePhotos,
        prefs.includeVideos,
        prefs.imageType == ImmichImageType.ORIGINAL,
        prefs.videoType == ImmichVideoType.ORIGINAL,
    )
