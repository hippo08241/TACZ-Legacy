package com.tacz.legacy.addon.scope

import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopeSettingsTest {
    @Test
    fun `the lines of the config are read`() {
        val (id, settings) = ScopeSettings.parse("  tacz:Scope_A  lpvo=true min=1.5 max=8 clicks=4 scale=2 fov=0 ")!!
        assertEquals(ResourceLocation("tacz", "scope_a"), id)
        assertTrue(settings.variable)
        assertEquals(1.5f, settings.minZoom)
        assertEquals(8f, settings.maxZoom)
        assertEquals(4, settings.clicks)
        assertEquals(2f, settings.opticScale)
        // 0은 전체 설정을 따른다는 뜻
        assertNull(settings.modelFov)
        assertNull(ScopeSettings.parse("tacz:scope_a min=abc"))
        assertNull(ScopeSettings.parse("   "))
    }

    @Test
    fun `scopes named lpvo are variable without an entry`() {
        val config = ScopePipConfig()
        assertTrue(config.settingsOf(ResourceLocation("other", "my_lpvo_1_8")).variable)
        assertFalse(config.settingsOf(ResourceLocation("tacz", "scope_acog_ta31")).variable)
        assertEquals(6f, config.settingsOf(ResourceLocation("tacz", "scope_lpvo_1_6")).maxZoom)
        config.scopes = listOf("tacz:scope_acog_ta31 lpvo=true")
        assertTrue(config.settingsOf(ResourceLocation("tacz", "scope_acog_ta31")).variable)
    }

    @Test
    fun `the wheel turns through the whole range and the zoom follows smoothly`() {
        val zoom = VariableZoom(1f)
        zoom.turn(1, 1f, 6f, 3)
        assertEquals(2.67f, zoom.target, 1e-4f)
        assertEquals(1f, zoom.current, 0f)
        zoom.advance(0.02f)
        assertTrue(zoom.current > 1f && zoom.current < zoom.target)
        repeat(20) { zoom.advance(0.05f) }
        assertEquals(zoom.target, zoom.current, 0f)
        repeat(5) { zoom.turn(1, 1f, 6f, 3) }
        assertEquals(6f, zoom.target, 0f)
        repeat(5) { zoom.turn(-1, 1f, 6f, 3) }
        assertEquals(1f, zoom.target, 0f)
    }
}
