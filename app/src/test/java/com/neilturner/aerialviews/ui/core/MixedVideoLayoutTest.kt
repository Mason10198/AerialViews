package com.neilturner.aerialviews.ui.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class MixedVideoLayoutTest {
    @Test
    fun `no prepared photos always plays solo`() {
        assertEquals(listOf(MixedVideoLayout.SOLO), mixedVideoChoices(0, MixedVideoLayout.SOLO))
    }

    @Test
    fun `any prepared photo can pair and two compatible photos can form a three pane layout`() {
        assertEquals(listOf(MixedVideoLayout.PAIR, MixedVideoLayout.STACK), mixedVideoChoices(2, MixedVideoLayout.SOLO))
        assertEquals(listOf(MixedVideoLayout.PAIR), mixedVideoChoices(0, MixedVideoLayout.SOLO, usablePhotos = 1))
    }

    @Test
    fun `does not repeat a layout when viable alternatives exist`() {
        assertEquals(listOf(MixedVideoLayout.STACK), mixedVideoChoices(2, MixedVideoLayout.PAIR))
    }
}
