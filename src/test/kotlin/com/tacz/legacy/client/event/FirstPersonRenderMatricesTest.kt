package com.tacz.legacy.client.event

import org.joml.Matrix4f
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstPersonRenderMatricesTest {

    /** 上游 getPositioningNodeInverse：模型没有对应的定位组时不移动，也不报错 */
    @Test
    fun `missing positioning path is the identity matrix`() {
        assertEquals(Matrix4f().identity(), FirstPersonRenderMatrices.buildPositioningNodeInverse(null))
    }

    @Test
    fun `isFinite rejects non finite matrices`() {
        val matrix = Matrix4f().identity()
        matrix.m30(Float.NaN)

        assertFalse(FirstPersonRenderMatrices.isFinite(matrix))
        assertTrue(FirstPersonRenderMatrices.isFinite(Matrix4f().identity()))
    }
}
