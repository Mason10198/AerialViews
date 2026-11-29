package com.neilturner.aerialviews.ui.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class CollageLayoutTest {
    @Test
    fun `every layout covers the screen with no overlapping tiles`() {
        for (count in 1..5) {
            val tiles = collageTiles(count)
            assertEquals(count, tiles.size)
            assertEquals(1.0, tiles.sumOf { ((it.right - it.left) * (it.bottom - it.top)).toDouble() }, 0.00001)
            tiles.forEachIndexed { i, tile ->
                assertTrue(tile.left >= 0f && tile.top >= 0f && tile.right <= 1.00001f && tile.bottom <= 1f)
                assertTrue(
                    tiles.drop(i + 1).none {
                        minOf(tile.right, it.right) - maxOf(tile.left, it.left) > 0.00001f &&
                            minOf(tile.bottom, it.bottom) - maxOf(tile.top, it.top) > 0.00001f
                    },
                )
            }
        }
    }

    @Test
    fun `auto fits five mixed photos but avoids severely cropping skinny portraits`() {
        assertEquals(5, selectCollage(listOf(0.65f, 1.15f, 1.15f, 1.15f, 1.15f), 16f / 9, "auto").size)
        assertEquals(listOf(0, 1, 2), selectCollage(List(5) { 0.48f }, 16f / 9, "auto"))
    }

    @Test
    fun `size is an upper bound and missing photos never block fallback`() {
        assertEquals(listOf(0), selectCollage(listOf(0.6f), 16f / 9, "5"))
        assertEquals(listOf(0, 2), selectCollage(listOf(0.6f, 1.7f, 0.7f, 0.8f), 16f / 9, "2"))
        assertEquals(3, selectCollage(List(5) { 0.6f }, 16f / 9, "3").size)
        assertEquals(4, selectCollage(List(4) { 0.6f }, 16f / 9, "5").size)
    }

    @Test
    fun `three portraits use height rather than forcing a portrait into a wide row`() {
        val tiles = adaptiveCollageTiles(listOf(0.50f, 0.60f, 0.70f), 16f / 9)
        assertTrue(tiles.all { it.top == 0f && it.bottom == 1f })
        assertEquals(1f, tiles.last().right)
    }

    @Test
    fun `a portrait with two wide photos uses a lead and a landscape stack`() {
        val tiles = adaptiveCollageTiles(listOf(0.60f, 1.70f, 1.70f), 16f / 9)
        assertEquals(1f, tiles.first().bottom)
        assertEquals(0.5f, tiles[1].bottom)
    }

    @Test
    fun `auto uses a compatible landscape companion instead of a solo portrait`() {
        assertEquals(listOf(0, 1), selectCollage(listOf(0.6f, 1.20f), 16f / 9, "auto"))
    }
}
