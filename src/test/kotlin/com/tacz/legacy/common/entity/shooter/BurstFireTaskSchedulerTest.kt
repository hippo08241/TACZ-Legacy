package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.common.foundation.GunTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.function.BooleanSupplier

class BurstFireTaskSchedulerTest {
    @After
    fun tearDown() {
        BurstFireTaskScheduler.resetForTests()
    }

    @Test
    fun `scheduler fires immediately and respects burst period`() {
        var now = 1_000L
        BurstFireTaskScheduler.currentTimeProvider = { now }

        val triggerTimes = mutableListOf<Long>()
        BurstFireTaskScheduler.addCycleTask(BooleanSupplier {
            triggerTimes += now
            true
        }, 100L, 3)

        assertEquals(listOf(1_000L), triggerTimes)

        now = 1_099L
        BurstFireTaskScheduler.tick()
        assertEquals(listOf(1_000L), triggerTimes)

        now = 1_100L
        BurstFireTaskScheduler.tick()
        assertEquals(listOf(1_000L, 1_100L), triggerTimes)

        now = 1_200L
        BurstFireTaskScheduler.tick()
        assertEquals(listOf(1_000L, 1_100L, 1_200L), triggerTimes)
    }

    @Test
    fun `scheduler stops when task returns false`() {
        var now = 2_000L
        BurstFireTaskScheduler.currentTimeProvider = { now }

        var callCount = 0
        BurstFireTaskScheduler.addCycleTask(BooleanSupplier {
            callCount += 1
            callCount < 2
        }, 50L, 5)

        assertEquals(1, callCount)

        now = 2_050L
        BurstFireTaskScheduler.tick()
        assertEquals(2, callCount)

        now = 2_200L
        BurstFireTaskScheduler.tick()
        assertEquals(2, callCount)
    }

    @Test
    fun `tasks may schedule other tasks while running`() {
        var now = 0L
        BurstFireTaskScheduler.currentTimeProvider = { now }
        var nested = 0
        BurstFireTaskScheduler.addCycleTask(BooleanSupplier {
            BurstFireTaskScheduler.addCycleTask(BooleanSupplier { nested += 1; true }, 10L, 10L, 1)
            true
        }, 10L, 10L, 2)
        BurstFireTaskScheduler.addCycleTask(BooleanSupplier { true }, 10L, 10L, 5)

        for (time in listOf(10L, 20L, 30L, 40L)) {
            now = time
            BurstFireTaskScheduler.tick()
        }
        assertEquals(2, nested)
    }

    /** 点射途中暂停单人游戏：恢复后按原来的间隔继续，不会一次打完剩下的子弹 */
    @Test
    fun `burst waits while the game is paused`() {
        try {
            var shots = 0
            BurstFireTaskScheduler.addCycleTask(BooleanSupplier { shots += 1; true }, 60_000L, 6)
            assertEquals(1, shots)

            val pausedAt = System.nanoTime()
            GunTime.updatePausedAt(true, pausedAt - 600_000_000_000L)
            BurstFireTaskScheduler.tick()
            GunTime.updatePausedAt(false, pausedAt)
            BurstFireTaskScheduler.tick()
            assertEquals(1, shots)
        } finally {
            GunTime.resetForTests()
        }
    }

    @Test
    fun `clear drops the remaining tasks`() {
        var now = 0L
        BurstFireTaskScheduler.currentTimeProvider = { now }
        var calls = 0
        BurstFireTaskScheduler.addCycleTask(BooleanSupplier { calls += 1; true }, 10L, -1)
        BurstFireTaskScheduler.clear()
        now = 1_000L
        BurstFireTaskScheduler.tick()
        assertEquals(1, calls)
    }
}
