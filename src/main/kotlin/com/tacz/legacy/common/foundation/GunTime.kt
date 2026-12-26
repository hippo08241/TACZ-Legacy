package com.tacz.legacy.common.foundation

/**
 * 枪械玩法与动画使用的时间（上游 util/time/GunTime）。
 *
 * 实体客户端上跟随单人游戏暂停：暂停期间时间不前进，换弹、拉栓、射击冷却、动画等都会停住，
 * 恢复后从暂停前的位置继续。专用服务端与多人游戏中不会暂停，等同于真实时间。
 * 单人游戏的集成服务端与客户端在同一个 JVM 中共用这一个时钟，两边一起停。
 *
 * 数值与 [System.currentTimeMillis] 同一量级（启动时对齐），因此 -1 等“从未发生”的哨兵值依然远离当前时间。
 * 需要真实时间（日志、显示的系统时间）时仍用 [System.currentTimeMillis]。
 */
public object GunTime {
    private class State(val pausedTotalNanos: Long, val pauseStartNanos: Long)

    private val originNanos: Long = System.nanoTime()
    private val originMillis: Long = System.currentTimeMillis()

    @Volatile
    private var state: State = State(0L, -1L)

    /** 单调递增的枪械时间（纳秒，起点任意） */
    @JvmStatic
    public fun nowNanos(): Long = elapsedAt(System.nanoTime(), state)

    /** 枪械时间（毫秒），启动时与 [System.currentTimeMillis] 对齐 */
    @JvmStatic
    public fun nowMillis(): Long = originMillis + (nowNanos() - originNanos) / 1_000_000L

    /** 当前是否处于暂停（计时停止） */
    @JvmStatic
    public fun isPaused(): Boolean = state.pauseStartNanos >= 0L

    /** 与上游 shouldTick 相同：暂停时为 false */
    @JvmStatic
    public fun shouldTick(): Boolean = !isPaused()

    /**
     * 由客户端每 tick / 每帧调用，告知当前是否暂停（Minecraft.isGamePaused）。
     * 状态切换时累计暂停时长。
     */
    @JvmStatic
    @Synchronized
    public fun updatePaused(paused: Boolean) {
        updatePausedAt(paused, System.nanoTime())
    }

    /** 时间在 [timestampMs] 之后不足 [durationMs]（上游 isWithin）。未设置（< 0）或在未来时为 false */
    @JvmStatic
    public fun isWithin(timestampMs: Long, durationMs: Long): Boolean {
        if (timestampMs < 0L || durationMs <= 0L) return false
        val elapsed = nowMillis() - timestampMs
        return elapsed in 0 until durationMs
    }

    // ---- 以下供测试注入时间 ----

    internal fun updatePausedAt(paused: Boolean, rawNanos: Long) {
        val current = state
        val currentlyPaused = current.pauseStartNanos >= 0L
        if (paused == currentlyPaused) return
        state = if (paused) {
            State(current.pausedTotalNanos, rawNanos)
        } else {
            State(current.pausedTotalNanos + (rawNanos - current.pauseStartNanos).coerceAtLeast(0L), -1L)
        }
    }

    internal fun nowNanosAt(rawNanos: Long): Long = elapsedAt(rawNanos, state)

    internal fun resetForTests() {
        state = State(0L, -1L)
    }

    private fun elapsedAt(rawNanos: Long, s: State): Long {
        val pausedNow = if (s.pauseStartNanos >= 0L) (rawNanos - s.pauseStartNanos).coerceAtLeast(0L) else 0L
        return rawNanos - s.pausedTotalNanos - pausedNow
    }
}
