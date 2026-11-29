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
    hasPortraitPhoto: Boolean,
    last: MixedVideoLayout?,
    usablePhotos: Int = readyPhotos,
): List<MixedVideoLayout> {
    val choices =
        MixedVideoLayout.entries.filter {
            when (it) {
                MixedVideoLayout.SOLO -> true
                MixedVideoLayout.PAIR -> usablePhotos >= 1 && hasPortraitPhoto
                MixedVideoLayout.STACK -> readyPhotos >= 2
            }
        }
    return choices.filterNot { it == last }.ifEmpty { choices }
}
