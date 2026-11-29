package com.neilturner.aerialviews.ui.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class PortraitCompanionDeadlineTest {
    @Test
    fun `ready companion is returned`() =
        runTest {
            assertEquals("portrait", awaitPortraitCompanion(CompletableDeferred("portrait")))
        }

    @Test
    fun `slow companion is canceled and falls back to single photo`() =
        runTest {
            val pending =
                backgroundScope.async {
                    delay(10_000)
                    "portrait"
                }
            assertNull(awaitPortraitCompanion(pending))
            assertTrue(pending.isCancelled)
        }
}
