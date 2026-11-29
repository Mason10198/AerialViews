package com.neilturner.aerialviews.ui.core

import kotlin.math.min

internal data class CollageTile(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    fun retainedArea(
        aspect: Float,
        screenAspect: Float,
    ): Float {
        val tileAspect = (right - left) / (bottom - top) * screenAspect
        return min(aspect / tileAspect, tileAspect / aspect)
    }
}

internal fun collageTiles(count: Int): List<CollageTile> =
    when (count) {
        1 -> listOf(CollageTile(0f, 0f, 1f, 1f))
        2 -> listOf(CollageTile(0f, 0f, 0.5f, 1f), CollageTile(0.5f, 0f, 1f, 1f))
        3 -> listOf(CollageTile(0f, 0f, 0.46f, 1f)) + grid(0.46f, 1)
        4 -> grid(0f, 2)
        5 -> listOf(CollageTile(0f, 0f, 0.38f, 1f)) + grid(0.38f, 2)
        else -> emptyList()
    }

private fun grid(
    left: Float,
    columns: Int,
): List<CollageTile> =
    List(columns * 2) { index ->
        val column = index % columns
        val row = index / columns
        val step = (1f - left) / columns
        CollageTile(left + step * column, row / 2f, left + step * (column + 1), (row + 1) / 2f)
    }

/** Keep playlist order on ties; score crop/letterboxing cost for each tile. The lead never moves. */
internal fun selectCollage(
    aspects: List<Float>,
    screenAspect: Float,
    setting: String,
): List<Int> {
    if (aspects.isEmpty()) return emptyList()
    val limit = if (setting == "auto") 5 else (setting.toIntOrNull() ?: 2).coerceIn(2, 5)
    val candidates = aspects.indices.drop(1).take(4)
    for (count in min(limit, candidates.size + 1) downTo 3) {
        val tiles = collageTiles(count)
        var best: List<Int>? = null
        var bestScore = -1f

        fun visit(
            order: List<Int>,
            left: List<Int>,
        ) {
            if (order.size < count) {
                for (index in left) visit(order + index, left - index)
                return
            }
            val scores = order.mapIndexed { i, photo -> tiles[i].retainedArea(aspects[photo], screenAspect) }
            if (setting == "auto" && scores.any { it < 0.46f }) return
            val score = scores.sum()
            if (score > bestScore) {
                bestScore = score
                best = order
            }
        }
        visit(listOf(0), candidates)
        best?.let { return it }
    }
    val portrait = candidates.firstOrNull { aspects[it] < 1f }
    return if (portrait != null) listOf(0, portrait) else listOf(0)
}
