package com.tacz.legacy.integration.shaderpack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class OptifineShadersTest {
    /** 与 OptiFine 的 Shaders 类一样用公开静态字段表示正在画阴影 */
    object FakeShaders {
        @JvmField
        var isShadowPass: Boolean = false

        @JvmField
        var wrongType: Int = 1
    }

    @Test
    fun `reads the shadow flag from the first class that exists`() {
        val field = OptifineShaders.findFlag(arrayOf("missing.Shaders", FakeShaders::class.java.name), "isShadowPass")
        listOf(true, false).forEach { shadow ->
            FakeShaders.isShadowPass = shadow
            assertEquals(shadow, OptifineShaders.isTrue(field))
        }
    }

    @Test
    fun `without OptiFine nothing counts as a shadow pass`() {
        assertNull(OptifineShaders.findFlag(arrayOf("missing.Shaders"), "isShadowPass"))
        assertNull(OptifineShaders.findFlag(arrayOf(FakeShaders::class.java.name), "wrongType"))
        assertFalse(ShaderPacks.isRenderShadow())
    }
}
