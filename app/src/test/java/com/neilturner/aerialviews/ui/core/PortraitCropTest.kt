package com.neilturner.aerialviews.ui.core

import com.neilturner.aerialviews.providers.immich.ImmichFaceBox
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

internal class PortraitCropTest {
    @Test
    fun `top face shifts crop without exposing pixels outside photo`() {
        val top = ImmichFaceBox(400, 800, 100, 10, 260, 130)
        assertEquals(CropTransform(2.5f, 0f, 0f), portraitCrop(400, 800, 1000, 1000, listOf(top)))
    }

    @Test
    fun `bottom face clips to the lower edge`() {
        val bottom = ImmichFaceBox(400, 800, 100, 670, 260, 790)
        assertEquals(CropTransform(2.5f, 0f, -1000f), portraitCrop(400, 800, 1000, 1000, listOf(bottom)))
    }

    @Test
    fun `mismatched or missing coordinates fall back to a centered fill`() {
        val wrong = ImmichFaceBox(800, 400, 100, 10, 260, 130)
        assertEquals(CropTransform(2.5f, 0f, -500f), portraitCrop(400, 800, 1000, 1000, listOf(wrong)))
        assertNull(portraitCrop(400, 800, 0, 1000, emptyList()))
    }

    @Test
    fun `when a group cannot fit the largest face wins`() {
        val small = ImmichFaceBox(400, 800, 100, 20, 145, 65)
        val big = ImmichFaceBox(400, 800, 100, 640, 260, 790)
        assertEquals(CropTransform(2.5f, 0f, -1000f), portraitCrop(400, 800, 1000, 1000, listOf(small, big)))
    }
}
