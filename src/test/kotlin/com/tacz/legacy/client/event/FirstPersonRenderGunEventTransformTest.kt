package com.tacz.legacy.client.event

import org.joml.Vector3f
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstPersonRenderGunEventTransformTest {
    @Test
    fun `build positioning inverse returns identity for missing path`() {
        val matrix = FirstPersonRenderMatrices.buildPositioningNodeInverse(null)

        assertEquals(1.0f, matrix.m00(), 1.0e-6f)
        assertEquals(1.0f, matrix.m11(), 1.0e-6f)
        assertEquals(1.0f, matrix.m22(), 1.0e-6f)
        assertEquals(1.0f, matrix.m33(), 1.0e-6f)
        assertEquals(0.0f, matrix.m30(), 1.0e-6f)
        assertEquals(0.0f, matrix.m31(), 1.0e-6f)
        assertEquals(0.0f, matrix.m32(), 1.0e-6f)
    }

    @Test
    fun `build positioning inverse converts root node pivot to camera space`() {
        val idleView = FirstPersonRenderMatrices.PositioningNode(
            x = 4.0f,
            y = 20.0f,
            z = -8.0f,
            xRot = 0.0f,
            yRot = 0.0f,
            zRot = 0.0f,
            hasParent = false,
        )

        val matrix = FirstPersonRenderMatrices.buildPositioningNodeInverse(listOf(idleView))

        assertEquals(-0.25f, matrix.m30(), 1.0e-6f)
        assertEquals(0.25f, matrix.m31(), 1.0e-6f)
        assertEquals(0.5f, matrix.m32(), 1.0e-6f)
        assertTrue(matrix.m00() > 0.99f)
        assertTrue(matrix.m11() > 0.99f)
        assertTrue(matrix.m22() > 0.99f)
    }

    @Test
    fun `mount offsets raise the aiming camera and leave the scope view nodes after them`() {
        val scopePos = listOf(FirstPersonRenderMatrices.PositioningNode(0f, 24f, 0f, 0f, 0f, 0f, false))
        val scopeView = listOf(FirstPersonRenderMatrices.PositioningNode(0f, -1f, 3f, 0f, 0f, 0f, true))

        val mounted = FirstPersonRenderMatrices.appendMountOffsets(scopePos, Vector3f(0f, 1.6f, 0f), null, Vector3f(0f, 0.8f, 0f))
        val plain = FirstPersonRenderMatrices.buildPositioningNodeInverse(scopePos + scopeView)
        val raised = FirstPersonRenderMatrices.buildPositioningNodeInverse(mounted + scopeView)

        // 模型 y 轴向下：瞄具抬高 2.4 单位，枪相对镜头下移同样的距离（反相矩阵里为 +y）
        assertEquals(plain.m31() + 2.4f / 16f, raised.m31(), 1.0e-6f)
        assertEquals(plain.m32(), raised.m32(), 1.0e-6f)
        assertEquals(scopePos, FirstPersonRenderMatrices.appendMountOffsets(scopePos, null, null))
    }

    @Test
    fun `resolve scope view switch index wraps zoom number and converts to zero based index`() {
        assertEquals(1, FirstPersonRenderMatrices.resolveScopeViewSwitchIndex(intArrayOf(2, 1), 0))
        assertEquals(0, FirstPersonRenderMatrices.resolveScopeViewSwitchIndex(intArrayOf(2, 1), 1))
        assertEquals(1, FirstPersonRenderMatrices.resolveScopeViewSwitchIndex(intArrayOf(2, 1), 2))
        assertEquals(0, FirstPersonRenderMatrices.resolveScopeViewSwitchIndex(null, 99))
    }

    @Test
    fun `build aiming positioning transform lerps from idle to scope view`() {
        val idleView = listOf(
            FirstPersonRenderMatrices.PositioningNode(0f, 24f, 0f, 0f, 0f, 0f, false),
        )
        val aimingView = listOf(
            FirstPersonRenderMatrices.PositioningNode(16f, 24f, 0f, 0f, 0f, 0f, false),
        )

        val matrix = FirstPersonRenderMatrices.buildAimingPositioningTransform(idleView, aimingView, 0.25f)

        assertEquals(-0.25f, matrix.m30(), 1.0e-6f)
        assertEquals(0.0f, matrix.m31(), 1.0e-6f)
        assertEquals(0.0f, matrix.m32(), 1.0e-6f)
    }
}