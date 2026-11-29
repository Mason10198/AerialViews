package com.neilturner.aerialviews.ui.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class PortraitPairMotionTest {
    @Test
    fun `fit modes never scale past the whole photo`() {
        for (effect in PortraitPairMotion.entries) {
            for (reverse in listOf(false, true)) {
                for (progress in listOf(-1f, 0f, 0.5f, 1f, 2f)) {
                    assertTrue(effect.zoom(progress, filled = false, reverse = reverse) in 0.93f..1f)
                }
            }
        }
    }

    @Test
    fun `drift moves the panes in opposite directions`() {
        val motion = PortraitPairMotion.DRIFT
        assertTrue(motion.zoom(1f, true, false) > motion.zoom(0f, true, false))
        assertTrue(motion.zoom(1f, true, true) < motion.zoom(0f, true, true))
    }

    @Test
    fun `fill zoom keeps the face anchor stationary without exposing background`() {
        val base = CropTransform(2f, 0f, -300f)
        val faceX = 100f * base.scale + base.x
        val faceY = 250f * base.scale + base.y
        val zoomed = base.zoomAround(1.07f, faceX, faceY)
        assertEquals(faceX, 100f * zoomed.scale + zoomed.x, 0.001f)
        assertEquals(faceY, 250f * zoomed.scale + zoomed.y, 0.001f)
        assertTrue(zoomed.x <= 0 && zoomed.x + 480 * zoomed.scale >= 960)
        assertTrue(zoomed.y <= 0 && zoomed.y + 800 * zoomed.scale >= 1080)
    }
}
