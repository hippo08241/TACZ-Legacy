package com.tacz.legacy.client.gameplay

import org.junit.Assert.assertEquals
import org.junit.Test

class ClientAimingProgressTest {
    @Test
    fun interpolatesBetweenTicks() {
        assertEquals(0.25f, ClientAimingProgress.lerp(0f, 0.5f, 0.5f), 1e-6f)
        assertEquals(0.5f, ClientAimingProgress.lerp(0f, 0.5f, 1.5f), 1e-6f) // partialTicks 超出范围时夹紧
        assertEquals(1f, ClientAimingProgress.lerp(1f, 1f, 0.3f), 0f)
    }

    @Test
    fun cameraAnimationIsDampedWhileScoped() {
        // 上游：1 - 进度 + 进度 / √倍率。不瞄准为 1，4 倍镜完全瞄准为 0.5
        assertEquals(1f, ClientAimingProgress.cameraAnimationMultiplier(0f, 4f), 1e-6f)
        assertEquals(0.5f, ClientAimingProgress.cameraAnimationMultiplier(1f, 4f), 1e-6f)
        assertEquals(1f, ClientAimingProgress.cameraAnimationMultiplier(1f, 1f), 1e-6f)
    }
}
