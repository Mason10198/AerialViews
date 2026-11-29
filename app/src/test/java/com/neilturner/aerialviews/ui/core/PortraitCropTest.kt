package com.neilturner.aerialviews.ui.core

import com.neilturner.aerialviews.providers.immich.ImmichFaceBox
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class PortraitCropTest {
    @Test
    fun `top face shifts crop without exposing pixels outside photo`() {
        val top = ImmichFaceBox(400, 800, 100, 10, 260, 130)
        assertEquals(CropTransform(2.5f, 0f, -25f), portraitCrop(400, 800, 1000, 1000, listOf(top)))
    }

    @Test
    fun `bottom face clips to the lower edge`() {
        val bottom = ImmichFaceBox(400, 800, 100, 670, 260, 790)
        assertEquals(CropTransform(2.5f, 0f, -975f), portraitCrop(400, 800, 1000, 1000, listOf(bottom)))
    }

    @Test
    fun `mismatched or missing coordinates fall back to a centered fill`() {
        val wrong = ImmichFaceBox(800, 400, 100, 10, 260, 130)
        assertEquals(CropTransform(2.5f, 0f, -500f), portraitCrop(400, 800, 1000, 1000, listOf(wrong)))
        assertNull(portraitCrop(400, 800, 0, 1000, emptyList()))
    }

    private fun face(
        top: Int,
        bottom: Int,
    ) = ImmichFaceBox(400, 800, 100, top, 260, bottom)

    private fun fullyVisible(
        box: ImmichFaceBox,
        crop: CropTransform,
    ): Boolean = box.boundingBoxY1 * crop.scale + crop.y >= -0.001f && box.boundingBoxY2 * crop.scale + crop.y <= 1000.001f

    @Test
    fun `all faces remain visible when the group fits even under maximum animation`() {
        val group = listOf(face(100, 150), face(230, 280), face(400, 490))
        var safe = Triple(0f, 0f, 0f)
        val crop = requireNotNull(portraitCrop(400, 800, 1000, 1000, group) { x, y, zoom -> safe = Triple(x, y, zoom) })
        assertTrue(group.all { fullyVisible(it, crop) })
        assertTrue(safe.third < 1.07f)
        val animated = crop.zoomAround(1.07f.coerceAtMost(safe.third), safe.first, safe.second)
        assertTrue(group.all { fullyVisible(it, animated) })
    }

    @Test
    fun `when a group cannot fit two smaller faces beat one large face`() {
        val group = listOf(face(20, 60), face(105, 165), face(610, 790))
        var safeZoom = 0f
        val crop = requireNotNull(portraitCrop(400, 800, 1000, 1000, group) { _, _, zoom -> safeZoom = zoom })
        assertEquals(listOf(true, true, false), group.map { fullyVisible(it, crop) })
        assertEquals(1f, safeZoom)
        assertEquals(crop, portraitCrop(400, 800, 1000, 1000, group.reversed()))
    }

    @Test
    fun `a high face that is already visible does not pull the crop upward`() {
        val group = listOf(face(215, 260), face(285, 335))
        val crop = requireNotNull(portraitCrop(400, 800, 1000, 1000, group))
        assertEquals(-500f, crop.y)
        assertTrue(group.all { fullyVisible(it, crop) })
    }

    @Test
    fun `a face just outside the center crop shifts only enough to fit`() {
        val group = listOf(face(175, 240), face(260, 310))
        val crop = requireNotNull(portraitCrop(400, 800, 1000, 1000, group))
        assertEquals(-437.5f, crop.y)
        assertTrue(group.all { fullyVisible(it, crop) })
    }

    @Test
    fun `coverage breaks ties between crops with the same full face count`() {
        val group = listOf(face(50, 100), face(440, 540))
        val crop = requireNotNull(portraitCrop(400, 800, 1000, 1000, group))
        assertEquals(1, group.count { fullyVisible(it, crop) })
        assertTrue(fullyVisible(group[0], crop))
        assertEquals(-125f, crop.y)
    }

    @Test
    fun `protect all fits the whole photo when opposite faces cannot both fit`() {
        val faces = listOf(face(10, 70), face(720, 790))
        assertEquals(CropTransform(1.25f, 250f, 0f), portraitCrop(400, 800, 1000, 1000, faces, protectAllFaces = true))
    }

    @Test
    fun `protect all falls back to fit if face data arrived too late`() {
        val expected = CropTransform(1.25f, 250f, 0f)
        assertEquals(expected, portraitCrop(400, 800, 1000, 1000, emptyList(), protectAllFaces = true))
    }
}
