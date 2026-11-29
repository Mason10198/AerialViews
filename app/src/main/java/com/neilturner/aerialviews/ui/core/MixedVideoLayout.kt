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
): List<MixedVideoLayout> {
    val choices = MixedVideoLayout.entries.filter { it.photos <= readyPhotos && (it != MixedVideoLayout.PAIR || hasPortraitPhoto) }
    return choices.filterNot { it == last }.ifEmpty { choices }
}
