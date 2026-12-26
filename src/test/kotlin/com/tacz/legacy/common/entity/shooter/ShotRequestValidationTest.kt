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
