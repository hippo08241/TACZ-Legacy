package com.tacz.legacy.common.entity.shooter

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShotRequestValidationTest {
    @Test
    fun rejectsNonFiniteAngles() {
        assertNull(ShotRequestValidation.resolveShotAngles(Float.NaN, 0f, 0f, 0f))
        assertNull(ShotRequestValidation.resolveShotAngles(0f, Float.POSITIVE_INFINITY, 0f, 0f))
    }

    @Test
    fun keepsClientAnglesWithinTolerance() {
        assertArrayEquals(floatArrayOf(10f, 100f), ShotRequestValidation.resolveShotAngles(10f, 100f, 5f, 90f), 0f)
        // 偏航角跨 ±180 也按最短角度比较
        assertArrayEquals(floatArrayOf(0f, 179f), ShotRequestValidation.resolveShotAngles(0f, 179f, 0f, -179f), 0f)
    }

    @Test
    fun fallsBackToServerAnglesWhenTooFar() {
        assertArrayEquals(floatArrayOf(0f, 0f), ShotRequestValidation.resolveShotAngles(0f, 90f, 0f, 0f), 0f)
        assertArrayEquals(floatArrayOf(-10f, 30f), ShotRequestValidation.resolveShotAngles(80f, 30f, -10f, 30f), 0f)
    }

    @Test
    fun clampsPitch() {
        assertArrayEquals(floatArrayOf(90f, 0f), ShotRequestValidation.resolveShotAngles(95f, 0f, 89f, 0f), 0f)
    }

    @Test
    fun networkWindowMatchesUpstream() {
        assertEquals(400L, ShotRequestValidation.networkLateToleranceMs(10.0)) // tick 至少按 50 ms 算
        assertEquals(460L, ShotRequestValidation.networkLateToleranceMs(80.0))
        assertTrue(ShotRequestValidation.isTimestampAcceptable(-300L, 50.0))
        assertFalse(ShotRequestValidation.isTimestampAcceptable(-301L, 50.0))
        assertTrue(ShotRequestValidation.isTimestampAcceptable(400L, 50.0))
        assertFalse(ShotRequestValidation.isTimestampAcceptable(401L, 50.0))
    }
}

class ShooterRebaseTimestampTest {
    @Test
    fun rebaseKeepsAbsoluteShootTimes() {
        val data = ShooterDataHolder()
        data.baseTimestamp = 10_000L
        data.shootTimestamp = 8_650L   // 实际时刻 18_650
        data.lastShootTimestamp = 8_575L
        data.rebaseTimestamp(18_700L)
        assertEquals(18_700L, data.baseTimestamp)
        assertEquals(18_650L, data.baseTimestamp + data.shootTimestamp)
        assertEquals(18_575L, data.baseTimestamp + data.lastShootTimestamp)
        // 未射击过的 -1 保持不变
        val fresh = ShooterDataHolder()
        fresh.rebaseTimestamp(5L)
        assertEquals(-1L, fresh.shootTimestamp)
    }

    /** 连射途中重新同步：新基准晚于最近两次射击，它们的相对时间都变成负数 */
    @Test
    fun shotsBeforeTheNewBaseStillCount() {
        val data = ShooterDataHolder()
        assertTrue(data.hasNeverShot())
        data.baseTimestamp = 0L
        data.shootTimestamp = 10_566L
        data.lastShootTimestamp = 10_466L
        data.rebaseTimestamp(10_700L)
        assertFalse(data.hasNeverShot())
        assertEquals(-134L, data.shootTimestamp)
        // 紧接着再同步一次（往返太久时会重试），实际时刻仍然不变
        data.rebaseTimestamp(10_900L)
        assertEquals(10_566L, data.baseTimestamp + data.shootTimestamp)
        assertEquals(10_466L, data.baseTimestamp + data.lastShootTimestamp)
    }

    @Test
    fun shiftedTimeNeverBecomesNotShot() {
        val data = ShooterDataHolder()
        data.baseTimestamp = 0L
        data.shootTimestamp = 99L
        data.lastShootTimestamp = 99L
        data.rebaseTimestamp(100L)
        assertFalse(data.hasNeverShot())
        assertEquals(-2L, data.shootTimestamp)
    }

    /** 切枪只清掉最近一次射击的时间 */
    @Test
    fun switchingGunsDoesNotLookLikeJoining() {
        val data = ShooterDataHolder()
        data.shootTimestamp = 200L
        data.lastShootTimestamp = 100L
        data.initialData()
        assertEquals(ShooterDataHolder.NOT_SHOT, data.shootTimestamp)
        assertFalse(data.hasNeverShot())
    }
}
