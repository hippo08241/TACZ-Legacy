package com.tacz.legacy.common.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BaseTimestampSyncTest {
    @Test
    fun `a late reply is synced again a limited number of times`() {
        assertFalse(BaseTimestampSync.shouldRetry(roundTripMs = 120, retries = 0))
        assertFalse(BaseTimestampSync.shouldRetry(roundTripMs = 300, retries = 0))
        assertTrue(BaseTimestampSync.shouldRetry(roundTripMs = 3000, retries = 0))
        assertTrue(BaseTimestampSync.shouldRetry(roundTripMs = 3000, retries = 4))
        assertFalse("a player with a high ping keeps the last result", BaseTimestampSync.shouldRetry(roundTripMs = 3000, retries = 5))
    }

    @Test
    fun `rejected shots do not replace a sync that is still on its way`() {
        assertFalse(BaseTimestampSync.isWaiting(sentAt = null, now = 1000))
        assertTrue(BaseTimestampSync.isWaiting(sentAt = 1000, now = 1100))
        assertFalse("lost reply", BaseTimestampSync.isWaiting(sentAt = 1000, now = 3000))
    }
}
