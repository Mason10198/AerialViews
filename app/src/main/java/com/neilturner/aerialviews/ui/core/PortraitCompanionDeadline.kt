package com.neilturner.aerialviews.ui.core

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withTimeoutOrNull

/** The primary photo must remain playable even if its speculative companion stalls. */
internal suspend fun <T> awaitPortraitCompanion(pending: Deferred<T>): T? =
    try {
        withTimeoutOrNull(350L) { pending.await() }
    } finally {
        // This job was started separately, so cancellation does not make the reveal wait for I/O.
        pending.cancel()
    }
