package com.tacz.legacy.client.renderer.scope

import org.joml.Matrix4f
import org.joml.Vector4f
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThermalLensCullingTest {
    // 카메라는 원점에서 -Z를 봄(바닐라 시점 행렬의 회전을 뺀 경우와 같음)
    private val viewProjection = Matrix4f().perspective(Math.toRadians(70.0).toFloat(), 16f / 9f, 0.05f, 1000f)
    private val lens = ThermalLensCulling.expand(floatArrayOf(0.45f, 0.40f, 0.55f, 0.60f))
    private val point = Vector4f()

    private fun overlaps(x: Double, y: Double, z: Double, half: Double = 0.3): Boolean =
        ThermalLensCulling.overlaps(viewProjection, x - half, y - half, z - half, x + half, y + half, z + half, lens, point)

    @Test
    fun `expand adds relative and absolute margin on each side`() {
        // 가로 0.1 × 0.25 + 0.03 = 0.055, 세로 0.2 × 0.25 + 0.03 = 0.08
        assertArrayEquals(floatArrayOf(0.395f, 0.32f, 0.605f, 0.68f), lens, 1e-5f)
    }

    @Test
    fun `entity in front of the lens is kept and one beside it is skipped`() {
        assertTrue(overlaps(0.0, 0.0, -10.0))
        // 화면 가로 약 0.7 위치: 렌즈(여유 포함 0.605까지) 밖
        assertFalse(overlaps(5.0, 0.0, -10.0))
        assertFalse(overlaps(0.0, 4.0, -10.0))
    }

    @Test
    fun `large or partially overlapping boxes are kept`() {
        // 중심은 렌즈 밖이지만 상자가 렌즈 범위까지 걸침
        assertTrue(overlaps(2.0, 0.0, -10.0, half = 1.5))
    }

    @Test
    fun `boxes behind or crossing the camera plane are kept conservatively`() {
        assertTrue(overlaps(0.0, 0.0, 10.0))
        assertTrue(overlaps(3.0, 0.0, 0.0, half = 0.5))
    }

    @Test
    fun `union grows the recorded lens rect`() {
        val first = ThermalLensCulling.union(null, floatArrayOf(0.4f, 0.4f, 0.5f, 0.5f))
        val merged = ThermalLensCulling.union(first, floatArrayOf(0.45f, 0.3f, 0.6f, 0.45f))
        assertArrayEquals(floatArrayOf(0.4f, 0.3f, 0.6f, 0.5f), merged, 1e-6f)
    }
}
