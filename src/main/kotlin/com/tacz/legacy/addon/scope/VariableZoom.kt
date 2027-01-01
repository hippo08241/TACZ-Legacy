package com.tacz.legacy.addon.scope

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/**
 * 变倍瞄具的当前倍率：滚轮一格改变目标倍率，实际倍率平滑地跟上（在对数上平滑，放大和缩小的手感相同）。
 */
internal class VariableZoom(initial: Float) {
    var target: Float = initial
        private set
    var current: Float = initial
        private set

    /** @param step 正数放大、负数缩小；[clicks] 格走完整个范围 */
    fun turn(step: Int, min: Float, max: Float, clicks: Int) {
        set((Math.round((target + step * (max - min) / clicks) * 100f) / 100f).coerceIn(min, max))
    }

    fun set(zoom: Float) {
        target = zoom
    }

    fun advance(seconds: Float) {
        if (abs(current - target) < 0.005f) {
            current = target
            return
        }
        val from = ln(current.coerceAtLeast(MIN).toDouble())
        val to = ln(target.coerceAtLeast(MIN).toDouble())
        current = exp(to + (from - to) * exp(-seconds.coerceIn(0f, 0.25f) / SMOOTH_SECONDS)).toFloat()
    }

    private companion object {
        const val MIN: Float = 0.05f

        /** 走完 95% 大约需要 0.13 秒 */
        const val SMOOTH_SECONDS: Double = 0.13 / 3
    }
}
