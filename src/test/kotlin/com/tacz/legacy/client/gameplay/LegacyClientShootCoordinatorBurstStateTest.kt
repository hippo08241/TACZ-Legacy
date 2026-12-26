package com.tacz.legacy.client.gameplay

import org.junit.Assert.assertEquals
import org.junit.Test

class LegacyClientShootCoordinatorBurstStateTest {
    @Test
    fun nonBurstPlaysSingleShot() {
        val plan = LegacyClientShootCoordinator.planShots(burst = false, burstCount = 3, burstIntervalMs = 60L, ammoCount = 30)
        assertEquals(1, plan.count)
        assertEquals(1L, plan.periodMs)
    }

    @Test
    fun burstUsesBurstCountAndInterval() {
        val plan = LegacyClientShootCoordinator.planShots(burst = true, burstCount = 3, burstIntervalMs = 60L, ammoCount = 30)
        assertEquals(3, plan.count)
        assertEquals(60L, plan.periodMs)
    }

    @Test
    fun burstIsLimitedByRemainingAmmo() {
        // 上游 maxCount = min(ammoCount, burstCount)：只剩 2 发时点射只播放 2 次效果
        val plan = LegacyClientShootCoordinator.planShots(burst = true, burstCount = 3, burstIntervalMs = 60L, ammoCount = 2)
        assertEquals(2, plan.count)
    }

    @Test
    fun zeroIntervalIsClampedToOneMillisecond() {
        val plan = LegacyClientShootCoordinator.planShots(burst = true, burstCount = 4, burstIntervalMs = 0L, ammoCount = Int.MAX_VALUE)
        assertEquals(4, plan.count)
        assertEquals(1L, plan.periodMs)
    }
}

class LegacyClientShootCoordinatorTimingTest {
    /**
     * 20 TPS 客户端按住开火键：每 tick 请求一次，冷却不足 50 ms 时预约在冷却结束时刻开火。
     * 返回实际开火时刻。
     */
    private fun simulate(intervalMs: Long, ticks: Int): List<Long> {
        val shots = ArrayList<Long>()
        var lastShot = -1L
        var pendingAt: Long? = null
        for (tick in 0 until ticks) {
            val now = tick * 50L
            pendingAt?.let {
                if (it <= now) {
                    lastShot = it
                    shots.add(it)
                    pendingAt = null
                }
            }
            if (pendingAt != null) continue
            val coolDown = LegacyClientShootCoordinator.coolDownMs(intervalMs, lastShot, now)
            if (coolDown >= LegacyClientShootCoordinator.SCHEDULE_WINDOW_MS) continue
            pendingAt = now + coolDown
        }
        return shots
    }

    @Test
    fun rpmIsNotQuantizedToTicks() {
        // 800 RPM = 75 ms；按 tick 量化会变成 100 ms（600 RPM）
        val shots = simulate(75L, 40)
        val intervals = shots.zipWithNext { a, b -> b - a }
        assertEquals(true, intervals.isNotEmpty())
        intervals.forEach { assertEquals(75L, it) }
    }

    @Test
    fun slowGunsFireOnTickBoundaryWithoutDelay() {
        // 600 RPM = 100 ms，正好是 2 tick
        val intervals = simulate(100L, 40).zipWithNext { a, b -> b - a }
        intervals.forEach { assertEquals(100L, it) }
    }

    @Test
    fun veryFastGunsAreLimitedToOneShotPerTick() {
        // 1200 RPM = 50 ms；1500 RPM = 40 ms：每 tick 只能接受一次请求，上游同样受此限制
        simulate(50L, 40).zipWithNext { a, b -> b - a }.forEach { assertEquals(50L, it) }
        simulate(40L, 40).zipWithNext { a, b -> b - a }.forEach { assertEquals(50L, it) }
    }

    @Test
    fun coolDownIsZeroBeforeFirstShot() {
        assertEquals(0L, LegacyClientShootCoordinator.coolDownMs(75L, -1L, 1000L))
        assertEquals(25L, LegacyClientShootCoordinator.coolDownMs(75L, 1000L, 1050L))
        assertEquals(0L, LegacyClientShootCoordinator.coolDownMs(75L, 1000L, 2000L))
    }
}

class LegacyClientShootCoordinatorWindowTest {
    @Test
    fun windowExcludesUnsetAndFutureTimestamps() {
        assertEquals(false, LegacyClientShootCoordinator.isWithin(-1L, 50L, 1000L))
        assertEquals(false, LegacyClientShootCoordinator.isWithin(1100L, 50L, 1000L))
        assertEquals(true, LegacyClientShootCoordinator.isWithin(1000L, 50L, 1000L))
        assertEquals(true, LegacyClientShootCoordinator.isWithin(1000L, 50L, 1049L))
        assertEquals(false, LegacyClientShootCoordinator.isWithin(1000L, 50L, 1050L))
        assertEquals(false, LegacyClientShootCoordinator.isWithin(1000L, 0L, 1000L))
    }
}
