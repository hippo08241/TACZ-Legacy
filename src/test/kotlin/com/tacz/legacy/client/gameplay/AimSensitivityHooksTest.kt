package com.tacz.legacy.client.gameplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AimSensitivityHooksTest {
    @Test
    fun noChangeWhenNotAiming() {
        val m = AimSensitivityHooks.sensitivityMultiplier(zoom = 4.0, aimingProgress = 0.0, originalFov = 70.0, baseMultiplier = 1.0, screenDistanceCoefficient = 1.33)
        assertEquals(1.0, m, 1e-9)
    }

    @Test
    fun fullyAimedUsesMdvRatio() {
        val fov = 70.0
        val zoom = 4.0
        val m = AimSensitivityHooks.sensitivityMultiplier(zoom, 1.0, fov, 1.0, 1.33)
        val zoomedFov = AimSensitivityHooks.magnificationToFov(zoom, fov)
        val expected = Math.atan(Math.tan(Math.toRadians(zoomedFov / 2)) * 1.33) / Math.atan(Math.tan(Math.toRadians(fov / 2)) * 1.33)
        assertEquals(expected, m, 1e-9)
        // 4 倍镜大约降到 1/4 左右
        assertTrue(m in 0.2..0.35)
    }

    @Test
    fun baseMultiplierScalesWithProgress() {
        val half = AimSensitivityHooks.sensitivityMultiplier(1.0, 0.5, 70.0, 0.5, 1.33)
        // 倍率 1 时 fov 不变，只剩 1 + (0.5 - 1) * 0.5
        assertEquals(0.75, half, 1e-9)
    }

    @Test
    fun fovProgressUsesEaseInExpo() {
        assertEquals(0.0, AimSensitivityHooks.easeInExpo(0.0), 0.0)
        assertEquals(1.0, AimSensitivityHooks.easeInExpo(1.0), 0.0)
        assertEquals(Math.pow(2.0, -5.0), AimSensitivityHooks.easeInExpo(0.5), 1e-12)
    }

    @Test
    fun crawlPitchStopsAtLimits() {
        // 1.12：newPitch = pitch - input * 0.15；负 pitch 为向上看
        // 当前 -40°，上限 45°：向上（正输入）最多再转 5°
        val up = AimSensitivityHooks.clampCrawlPitchInput(1000.0, -40.0, 45.0, 30.0)
        assertEquals(-45.0, -40.0 - up * 0.15, 1e-9)
        // 当前 25°，下限 30°：向下（负输入）最多再转 5°
        val down = AimSensitivityHooks.clampCrawlPitchInput(-1000.0, 25.0, 45.0, 30.0)
        assertEquals(30.0, 25.0 - down * 0.15, 1e-9)
        // 范围内的小输入不变
        assertEquals(10.0, AimSensitivityHooks.clampCrawlPitchInput(10.0, 0.0, 45.0, 30.0), 0.0)
    }

    @Test
    fun crawlPitchOutsideRangeCanOnlyReturn() {
        // 趴下前已经在看 80°（超出 30°）：不允许继续往下，但可以往上回到范围内
        assertEquals(0.0, AimSensitivityHooks.clampCrawlPitchInput(-50.0, 80.0, 45.0, 30.0), 0.0)
        assertEquals(50.0, AimSensitivityHooks.clampCrawlPitchInput(50.0, 80.0, 45.0, 30.0), 0.0)
    }
}
