package com.neilturner.aerialviews.providers.immich

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CancellationException

internal class ImmichVideoPreloaderTest {
    @Test
    fun `copies exactly the advertised length`() {
        val data = ByteArray(90_000) { it.toByte() }
        val out = ByteArrayOutputStream()
        copyImmichVideo(data.inputStream(), out, 80_000) {}
        assertArrayEquals(data.copyOf(80_000), out.toByteArray())
    }

    @Test
    fun `rejects a partial download`() {
        assertThrows<IOException> {
            copyImmichVideo(byteArrayOf(1, 2).inputStream(), ByteArrayOutputStream(), 3) {}
        }
    }

    @Test
    fun `cancellation is checked while copying`() {
        var calls = 0
        assertThrows<CancellationException> {
            copyImmichVideo(ByteArray(90_000).inputStream(), ByteArrayOutputStream(), 90_000) {
                if (++calls > 1) throw CancellationException()
            }
        }
    }
}
