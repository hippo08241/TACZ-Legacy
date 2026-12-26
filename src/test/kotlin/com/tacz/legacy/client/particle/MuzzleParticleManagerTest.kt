package com.tacz.legacy.client.particle

import com.google.gson.JsonParser
import com.tacz.legacy.client.particle.snowstorm.SnowstormDefinition
import com.tacz.legacy.client.particle.snowstorm.SnowstormEmitter
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MuzzleParticleManagerTest {
    @Test
    fun `attachment scale keeps sentinel when unscaled and uses builtin default otherwise`() {
        assertEquals(0f, MuzzleParticleManager.applyAttachmentScale(0f, 15f, 1f), 1e-6f)
        assertEquals(30f, MuzzleParticleManager.applyAttachmentScale(0f, 15f, 2f), 1e-6f)
        assertEquals(20f, MuzzleParticleManager.applyAttachmentScale(10f, 15f, 2f), 1e-6f)
    }

    @Test
    fun `flash light boost follows upstream limits`() {
        // 暗处：最多 +10
        assertEquals(10, MuzzleParticleManager.boostedBlockLight(0, 15))
        // 上限 12
        assertEquals(12, MuzzleParticleManager.boostedBlockLight(5, 15))
        // 环境已经够亮
        assertEquals(13, MuzzleParticleManager.boostedBlockLight(13, 15))
        // flash_light_level 低于环境时保留环境
        assertEquals(8, MuzzleParticleManager.boostedBlockLight(8, 4))
    }

    @Test
    fun `attachment raw data parses hiders, scales, silence and directions`() {
        val raw = JsonParser().parse(
            """{"flash_hider": 0.5, "smoke_hider": 0.25, "smoke_speed_scale": 1.5, "smoke_count_scale": 2,
               "smoke_directions": [{"plane_angle": 90, "out_angle": 0}], "smoke_spread_angle": 15}""",
        ).asJsonObject
        val silence = JsonParser().parse("""{"distance_addend": -64, "use_silence_sound": true}""")
        val effect = MuzzleParticleManager.attachmentEffectFromRaw(7.5f, raw, silence)
        assertEquals(7.5f, effect.offsetBb, 1e-6f)
        assertEquals(0.5f, effect.flashScale, 1e-6f)
        assertTrue(effect.hasFlashHider)
        assertEquals(0.25f, effect.smokeScale, 1e-6f)
        assertEquals(1.5f, effect.smokeSpeedScale, 1e-6f)
        assertEquals(2f, effect.smokeCountScale, 1e-6f)
        assertTrue(effect.silenced)
        val directions = effect.smokeDirectionConfig
        assertNotNull(directions)
        assertTrue(directions!!.angleMode())
        assertEquals(15f, directions.spread(), 1e-6f)
        // plane 90° → 正上方
        assertEquals(1f, directions.directions()[0][1], 1e-5f)
    }

    @Test
    fun `attachment without overrides keeps neutral effect`() {
        val effect = MuzzleParticleManager.attachmentEffectFromRaw(0f, JsonParser().parse("{}").asJsonObject, null)
        assertEquals(1f, effect.flashScale, 1e-6f)
        assertFalse(effect.hasFlashHider)
        assertFalse(effect.silenced)
        assertNull(effect.smokeDirectionConfig)
    }

    @Test
    fun `hand to world tan ratio matches projection math`() {
        assertEquals(1f, MuzzleParticleManager.handToWorldTanRatio(70f, 70f), 1e-6f)
        val expected = (Math.tan(Math.toRadians(30.0)) / Math.tan(Math.toRadians(35.0))).toFloat()
        assertEquals(expected, MuzzleParticleManager.handToWorldTanRatio(60f, 70f), 1e-6f)
    }

    @Test
    fun `smoke direction variables are flattened with zeroed unused slots`() {
        val json = JsonParser().parse(
            """{"format_version":"1.10.0","particle_effect":{"description":{"identifier":"tacz:test"},"components":{}}}""",
        ).asJsonObject
        val emitter = SnowstormEmitter(SnowstormDefinition.parse(json, ResourceLocation("tacz", "test")))
        val direction = SmokeDirection(arrayOf(floatArrayOf(0f, 1f, 0f)), 0.2f, angleMode = false)
        MuzzleParticleManager.writeSmokeDirectionVariables(emitter, direction)
        emitter.tick(0f)
        assertEquals(1.0, emitter.scope.get("v.smoke_dir_n"), 1e-6)
        assertEquals(1.0, emitter.scope.get("v.smoke_dir0_y"), 1e-6)
        // 正交基 u = (-y, x) / |xy| → (-1, 0)
        assertEquals(-1.0, emitter.scope.get("v.smoke_u0_x"), 1e-6)
        assertEquals(0.0, emitter.scope.get("v.smoke_dir3_x"), 1e-6)
        assertEquals(0.0, emitter.scope.get("v.smoke_angle_mode"), 1e-6)
    }

    @Test
    fun `gun display smoke direction flips render space axes`() {
        val config = SmokeDirectionData.parse(null, null, JsonParser().parse("[1, 1, 0]"), null)
        assertNotNull(config)
        assertFalse(config!!.angleMode())
        assertEquals(SmokeDirectionData.DEFAULT_SPREAD, config.spread(), 1e-6f)
        assertEquals((1 / Math.sqrt(2.0)).toFloat(), config.directions()[0][0], 1e-5f)
        // 零向量视为未配置
        assertNull(SmokeDirectionData.parse(null, null, JsonParser().parse("[0, 0, 0]"), null))
    }
}
