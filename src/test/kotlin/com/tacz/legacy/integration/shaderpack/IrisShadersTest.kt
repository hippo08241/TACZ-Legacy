package com.tacz.legacy.integration.shaderpack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class IrisShadersTest {
    @Test
    fun `without an Iris port no shader pack is in use`() {
        assertNull(IrisShaders.findApi("missing.IrisApi"))
        assertFalse(IrisShaders.isPresent())
        assertFalse(ShaderPacks.isInUse())
        assertFalse(ShaderPacks.isRenderShadow())
    }

    @Test
    fun `finds the API class when it exists`() {
        assertEquals(IrisShadersTest::class.java, IrisShaders.findApi(IrisShadersTest::class.java.name))
    }
}
