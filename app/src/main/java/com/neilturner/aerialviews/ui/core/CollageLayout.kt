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

internal fun adaptiveCollageTiles(
    aspects: List<Float>,
    screenAspect: Float,
): List<CollageTile> {
    val count = aspects.size
    val basic = collageTiles(count)
    if (count !in 2..3 || aspects.any { it <= 0f || !it.isFinite() }) return basic
    val sum = aspects.sum()
    var x = 0f
    val columns =
        aspects.mapIndexed { i, aspect ->
            val next = if (i == count - 1) 1f else x + aspect / sum
            CollageTile(x, 0f, next, 1f).also { x = next }
        }

    fun score(tiles: List<CollageTile>) = tiles.mapIndexed { i, tile -> tile.retainedArea(aspects[i], screenAspect) }.minOrNull() ?: 0f
    if (score(columns) > score(basic)) return columns
    return basic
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
    var bestAuto: List<Int>? = null
    var bestAutoScore = -1f
    for (count in min(limit, candidates.size + 1) downTo if (setting == "auto") 2 else 3) {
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
            val tiles = adaptiveCollageTiles(order.map { aspects[it] }, screenAspect)
            val scores = order.mapIndexed { i, photo -> tiles[i].retainedArea(aspects[photo], screenAspect) }
            val weakest = scores.minOrNull() ?: return
            if (setting == "auto" && weakest < 0.56f && count > 2) return
            // Reward a bigger grid only when it does not cost much usable picture area.
            val score = if (setting == "auto") 0.55f * weakest + 0.45f * scores.average().toFloat() + 0.035f * count else scores.sum()
            if (score > bestScore) {
                bestScore = score
                best = order
            }
        }
        visit(listOf(0), candidates)
        if (setting != "auto") best?.let { return it }
        if (best != null && bestScore > bestAutoScore) {
            bestAuto = best
            bestAutoScore = bestScore
        }
    }
    bestAuto?.let { return it }
    val best =
        if (setting == "2") {
            candidates.firstOrNull { aspects[it] < 1f }
        } else {
            candidates.maxByOrNull { min(aspects[0] + aspects[it], screenAspect) / maxOf(aspects[0] + aspects[it], screenAspect) }
        }
    return if (best != null) listOf(0, best) else listOf(0)
}
