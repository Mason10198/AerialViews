package com.neilturner.aerialviews.ui.core

internal enum class MixedVideoLayout(
    val photos: Int,
) {
    SOLO(0),
    PAIR(1),
    STACK(2),
}

internal fun mixedVideoChoices(
    readyPhotos: Int,
    last: MixedVideoLayout?,
    usablePhotos: Int = readyPhotos,
): List<MixedVideoLayout> {
    val choices =
        buildList {
            if (usablePhotos > 0) add(MixedVideoLayout.PAIR)
            if (readyPhotos >= 2) add(MixedVideoLayout.STACK)
        }
    if (choices.isEmpty()) return listOf(MixedVideoLayout.SOLO)
    return choices.filterNot { it == last }.ifEmpty { choices }
}

internal fun photoFitScore(
    aspect: Float,
    tileAspect: Float,
): Float = if (aspect > 0f && tileAspect > 0f) minOf(aspect / tileAspect, tileAspect / aspect) else 0f
