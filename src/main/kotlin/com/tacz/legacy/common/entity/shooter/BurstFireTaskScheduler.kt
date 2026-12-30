package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.common.foundation.GunTime
import java.util.function.BooleanSupplier

/**
 * 轻量级循环任务调度器，对齐上游 CycleTaskHelper 的 burst 连发节拍语义：
 * - 注册时立刻执行一次
 * - 后续由服务端 tick 驱动
 * - 周期内若服务器掉 tick，会在下一次 tick 时补执行遗漏周期
 * - 时间用 [GunTime]：单人游戏暂停期间不前进，恢复后不会一次补完剩下的点射
 */
internal object BurstFireTaskScheduler {
    @Volatile
    internal var currentTimeProvider: () -> Long = GunTime::nowMillis

    private val tasks: MutableList<CycleTask> = mutableListOf()

    @Synchronized
    internal fun addCycleTask(task: BooleanSupplier, periodMs: Long, cycles: Int) {
        addCycleTask(task, 0L, periodMs, cycles)
    }

    @Synchronized
    internal fun addCycleTask(task: BooleanSupplier, delayMs: Long, periodMs: Long, cycles: Int) {
        if (cycles == 0) {
            return
        }
        val now = currentTimeProvider()
        if (delayMs <= 0) {
            // immediate first execution
            if (!task.asBoolean) {
                return
            }
            val remainingCycles = if (cycles < 0) -1 else cycles - 1
            if (remainingCycles == 0) {
                return
            }
            tasks += CycleTask(
                task = task,
                nextRunAtMs = now + periodMs.coerceAtLeast(1L),
                periodMs = periodMs.coerceAtLeast(1L),
                remainingCycles = remainingCycles,
            )
        } else {
            // delayed first execution
            tasks += CycleTask(
                task = task,
                nextRunAtMs = now + delayMs,
                periodMs = periodMs.coerceAtLeast(1L),
                remainingCycles = cycles,
            )
        }
    }

    @Synchronized
    internal fun tick() {
        if (tasks.isEmpty()) {
            return
        }
        val now = currentTimeProvider()
        // 先取出再执行（上游 TEMP_CYCLE_TASKS）：任务执行时可能登记新任务，新任务从下一次 tick 开始
        val running = ArrayList(tasks)
        tasks.clear()
        running.removeIf { !it.tick(now) }
        tasks.addAll(0, running)
    }

    /** 服务器关闭时丢弃剩余任务，否则会留到下一个存档里执行（上游 GunTime.epoch） */
    @Synchronized
    internal fun clear() {
        tasks.clear()
    }

    @Synchronized
    internal fun resetForTests() {
        tasks.clear()
        currentTimeProvider = GunTime::nowMillis
    }

    private class CycleTask(
        private val task: BooleanSupplier,
        private var nextRunAtMs: Long,
        private val periodMs: Long,
        private var remainingCycles: Int,
    ) {
        fun tick(now: Long): Boolean {
            while (now >= nextRunAtMs) {
                if (!task.asBoolean) {
                    return false
                }
                if (remainingCycles > 0) {
                    remainingCycles -= 1
                    if (remainingCycles == 0) {
                        return false
                    }
                }
                nextRunAtMs += periodMs
            }
            return true
        }
    }
}