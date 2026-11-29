package com.neilturner.aerialviews.ui.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class MixedVideoLayoutTest {
    @Test
    fun `no prepared photos always plays solo`() {
        assertEquals(listOf(MixedVideoLayout.SOLO), mixedVideoChoices(0, false, MixedVideoLayout.SOLO))
    }

    @Test
    fun `pair requires a portrait but stacks can use two landscape photos`() {
        assertEquals(listOf(MixedVideoLayout.STACK), mixedVideoChoices(2, false, MixedVideoLayout.SOLO))
        assertEquals(listOf(MixedVideoLayout.PAIR), mixedVideoChoices(1, true, MixedVideoLayout.SOLO))
    }

    @Test
    fun `does not repeat a layout when viable alternatives exist`() {
        assertEquals(listOf(MixedVideoLayout.SOLO, MixedVideoLayout.STACK), mixedVideoChoices(2, true, MixedVideoLayout.PAIR))
    }
}
