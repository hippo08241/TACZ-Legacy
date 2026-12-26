package com.tacz.legacy.util.math

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecondOrderDynamicsTest {
    private val ms = 1_000_000L

    /** 按上游后台线程的方式逐步推进 */
    private fun upstreamSteps(f: Float, z: Float, r: Float, target: Float, steps: Int): Float {
        val k1 = (z / (Math.PI * f)).toFloat()
        val k2 = (1 / ((2 * Math.PI * f) * (2 * Math.PI * f))).toFloat()
        val k3 = (r * z / (2 * Math.PI * f)).toFloat()
        var py = 0f
        var pyd = 0f
        var px = 0f
        repeat(steps) {
            val t = 0.05f
            val xd = (target - px) / t
            val y = py + t * pyd
            pyd += t * (px + k3 * xd - py - k1 * pyd) / k2
            px = target
            py = y
        }
        return py + 0.05f * pyd
    }

    @Test
    fun `progress depends on elapsed time not on call count`() {
        // 同样 300ms：60 帧/秒调用与 240 帧/秒调用结果一致
        val slow = SecondOrderDynamics(1.2f, 1.2f, 0.5f, 0f)
        val fast = SecondOrderDynamics(1.2f, 1.2f, 0.5f, 0f)
        slow.updateAt(1f, 0L)
        fast.updateAt(1f, 0L)
        var slowValue = 0f
        var fastValue = 0f
        for (frame in 1..18) slowValue = slow.updateAt(1f, frame * 300L * ms / 18)
        for (frame in 1..72) fastValue = fast.updateAt(1f, frame * 300L * ms / 72)
        assertEquals(slowValue, fastValue, 1e-4f)
    }

    @Test
    fun `matches upstream background thread step count`() {
        val dynamics = SecondOrderDynamics(1.2f, 1.2f, 0.5f, 0f)
        dynamics.updateAt(1f, 0L)
        // 上游每 6ms 一步：120ms = 20 步
        val value = dynamics.updateAt(1f, 120L * ms)
        assertEquals(upstreamSteps(1.2f, 1.2f, 0.5f, 1f, 20), value, 1e-5f)
    }

    @Test
    fun `repeated calls within one step period do not advance`() {
        val dynamics = SecondOrderDynamics(0.5f, 1.2f, 0.5f, 70f)
        dynamics.updateAt(40f, 0L)
        val first = dynamics.updateAt(40f, 3L * ms)
        val second = dynamics.updateAt(40f, 5L * ms)
        assertEquals(70f, first, 1e-6f)
        assertEquals(70f, second, 1e-6f)
    }

    @Test
    fun `long gaps are capped but still converge`() {
        val dynamics = SecondOrderDynamics(1.2f, 1.2f, 0.5f, 0f)
        dynamics.updateAt(1f, 0L)
        val value = dynamics.updateAt(1f, 60_000L * ms)
        assertTrue("value=$value", kotlin.math.abs(value - 1f) < 1e-3f)
    }
}
