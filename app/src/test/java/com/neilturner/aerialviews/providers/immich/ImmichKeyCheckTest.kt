package com.neilturner.aerialviews.providers.immich

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import retrofit2.Response

internal class ImmichKeyCheckTest {
    private val required = requiredImmichScopes(true, true, false, false)

    @Test
    fun `restricted key reports missing playback and optional faces separately`() =
        runTest {
            val api = mockk<ImmichApi>()
            coEvery { api.getCurrentApiKey("fixture") } returns Response.success(ImmichKeyScopes(setOf("album.read", "asset.read")))
            val result = checkImmichKey(api, " fixture ", required)
            assertEquals(ImmichKeyStatus.VERIFIED, result.status)
            assertTrue(result.hasMissingRequired)
            assertEquals(mapOf("album.read" to true, "asset.read" to true, "asset.view" to false, "face.read" to false), result.permissions)
        }

    @Test
    fun `all scope satisfies originals and face checks`() =
        runTest {
            val api = mockk<ImmichApi>()
            coEvery { api.getCurrentApiKey("fixture") } returns Response.success(ImmichKeyScopes(setOf("all")))
            val originals = requiredImmichScopes(true, true, true, true)
            assertEquals(setOf("album.read", "asset.read", "asset.download"), originals)
            val result = checkImmichKey(api, "fixture", originals)
            assertFalse(result.hasMissingRequired)
            assertTrue(result.permissions.values.all { it })
        }

    @Test
    fun `invalid keys are not confused with unsupported inspection`() =
        runTest {
            val api = mockk<ImmichApi>()
            coEvery { api.getCurrentApiKey("invalid") } returns Response.error(401, "".toResponseBody())
            coEvery { api.getCurrentApiKey("unsupported") } returns Response.error(404, "".toResponseBody())
            assertEquals(ImmichKeyStatus.INVALID, checkImmichKey(api, "invalid", required).status)
            assertEquals(ImmichKeyStatus.UNVERIFIED, checkImmichKey(api, "unsupported", required).status)
            assertEquals(ImmichKeyStatus.EMPTY, checkImmichKey(api, "", required).status)
        }
}
