package com.tacz.legacy.client.model.functional

import org.joml.Matrix4f
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 上游 RangefinderManager 与弹着点方框的计算部分 */
class RangefinderTest {
    @Test
    fun `distance is rounded and padded to the digits of the limit`() {
        assertEquals("007", RangefinderManager.formatDistance(7.4, 512f))
        assertEquals("008", RangefinderManager.formatDistance(7.5, 512f))
        assertEquals("0300", RangefinderManager.formatDistance(300.0, 1024f))
    }

    @Test
    fun `drop follows the per tick bullet simulation`() {
        // 每 tick 10 格、无阻力：第 1 tick 不下坠，之后每 tick 累加重力
        assertEquals(0.0, RangefinderManager.calculateDrop(10.0, 0.0, 10f, 0.1f, 0f), 1e-6)
        assertEquals(-0.1, RangefinderManager.calculateDrop(20.0, 0.0, 10f, 0.1f, 0f), 1e-6)
        assertEquals(-0.3, RangefinderManager.calculateDrop(30.0, 0.0, 10f, 0.1f, 0f), 1e-6)
        // 阻力让同样距离飞得更久，下坠更多
        assertTrue(RangefinderManager.calculateDrop(30.0, 0.0, 10f, 0.1f, 0.05f) < -0.3)
    }

    @Test
    fun `drop is projected with the world fov`() {
        // 90° 视场下 tan(45°)=1：下坠 / 距离 就是屏幕比例，向下为正
        assertEquals(0.01f, RangefinderManager.projectDrop(-1.0, 100.0, 90f), 1e-6f)
        assertTrue(RangefinderManager.projectDrop(-1.0, 100.0, 30f) > 0.03f)
    }

    @Test
    fun `box offset lands on the projected screen position`() {
        val projection = Matrix4f().perspective(Math.toRadians(70.0).toFloat(), 1.6f, 0.05f, 100f)
        // 文字平面 y 向下，在相机前方 1 格、略微偏上
        val pose = Matrix4f().translate(0f, 0.02f, -1f).scale(1f / 150f, -1f / 150f, -1f / 150f)
        val offset = RangefinderManager.calibratedYOffset(pose, projection, 0.1f)
        val point = projection.transform(pose.transform(org.joml.Vector4f(0f, offset, 0f, 1f)))
        assertEquals(-0.1f, point.y / point.w, 1e-5f)
    }
}
