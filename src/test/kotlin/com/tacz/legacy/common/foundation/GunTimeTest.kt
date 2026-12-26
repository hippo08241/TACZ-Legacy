package com.tacz.legacy.common.foundation

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GunTimeTest {
    @After
    fun reset() {
        GunTime.resetForTests()
    }

    @Test
    fun pauseStopsTimeAndResumesFromSamePoint() {
        GunTime.resetForTests()
        val t0 = 1_000_000_000L
        val before = GunTime.nowNanosAt(t0)
        GunTime.updatePausedAt(true, t0)
        // 暂停 5 秒：时间不前进
        assertEquals(before, GunTime.nowNanosAt(t0 + 5_000_000_000L))
        GunTime.updatePausedAt(false, t0 + 5_000_000_000L)
        // 恢复后再过 1 秒：只前进 1 秒
        assertEquals(before + 1_000_000_000L, GunTime.nowNanosAt(t0 + 6_000_000_000L))
    }

    @Test
    fun repeatedStateUpdatesAreIgnored() {
        GunTime.resetForTests()
        val t0 = 2_000_000_000L
        val before = GunTime.nowNanosAt(t0)
        GunTime.updatePausedAt(true, t0)
        GunTime.updatePausedAt(true, t0 + 1_000_000_000L) // 重复的暂停不重置起点
        GunTime.updatePausedAt(false, t0 + 3_000_000_000L)
        GunTime.updatePausedAt(false, t0 + 4_000_000_000L)
        assertEquals(before + 1_000_000_000L, GunTime.nowNanosAt(t0 + 4_000_000_000L))
    }

    @Test
    fun millisStartAlignedWithWallClockAndWithinWindow() {
        GunTime.resetForTests()
        assertTrue(Math.abs(GunTime.nowMillis() - System.currentTimeMillis()) < 1_000L)
        assertTrue(GunTime.isWithin(GunTime.nowMillis(), 1_000L))
        assertFalse(GunTime.isWithin(-1L, 1_000L))
        assertFalse(GunTime.isWithin(GunTime.nowMillis() + 10_000L, 1_000L))
        assertTrue(GunTime.shouldTick())
    }
}
