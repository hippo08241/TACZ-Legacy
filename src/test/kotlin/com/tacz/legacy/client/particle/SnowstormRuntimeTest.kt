package com.tacz.legacy.client.particle

import com.google.gson.JsonParser
import com.tacz.legacy.client.particle.molang.MolangExpression
import com.tacz.legacy.client.particle.molang.MolangScope
import com.tacz.legacy.client.particle.snowstorm.SnowstormDefinition
import com.tacz.legacy.client.particle.snowstorm.SnowstormEmitter
import net.minecraft.util.ResourceLocation
import org.joml.Matrix4f
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Random

class SnowstormRuntimeTest {
    private fun eval(source: String, scope: MolangScope = MolangScope(Random(1))): Double =
        MolangExpression.parse(source).evaluate(scope)

    private fun loadPackDefinition(name: String): SnowstormDefinition {
        val path = "assets/tacz/custom/tacz_default_gun/assets/tacz/particle_definitions/$name.particle.json"
        val stream = javaClass.classLoader.getResourceAsStream(path)
        assertNotNull("missing $path", stream)
        val json = InputStreamReader(stream!!, StandardCharsets.UTF_8).use { JsonParser().parse(it).asJsonObject }
        return SnowstormDefinition.parse(json, ResourceLocation("tacz", name))
    }

    @Test
    fun `molang arithmetic precedence and comparisons`() {
        assertEquals(7.0, eval("1 + 2 * 3"), 1e-9)
        assertEquals(9.0, eval("(1 + 2) * 3"), 1e-9)
        assertEquals(1.0, eval("2 >= 2 && 3 != 4"), 1e-9)
        assertEquals(0.0, eval("!(1 < 2)"), 1e-9)
        assertEquals(-4.0, eval("-2 * 2"), 1e-9)
        assertEquals(0.0, eval("5 / 0"), 1e-9)
    }

    @Test
    fun `molang ternary is right associative and supports missing else`() {
        assertEquals(3.0, eval("0 ? 1 : 0 ? 2 : 3"), 1e-9)
        assertEquals(2.0, eval("0 ? 1 : 1 ? 2 : 3"), 1e-9)
        assertEquals(0.0, eval("0 ? 5"), 1e-9)
    }

    @Test
    fun `molang variables are case insensitive with long prefixes`() {
        val scope = MolangScope()
        scope.setVariable("Muzzle_Scale", 2.0)
        assertEquals(2.0, eval("variable.muzzle_scale", scope), 1e-9)
        assertEquals(0.9, eval("(v.muzzle_scale == 0 ? 0.5 : v.muzzle_scale) * 0.45", scope), 1e-9)
        assertEquals(0.225, eval("(v.undefined_value == 0 ? 0.5 : v.undefined_value) * 0.45", scope), 1e-9)
    }

    @Test
    fun `molang math uses degrees`() {
        assertEquals(1.0, eval("math.cos(0)"), 1e-9)
        assertEquals(1.0, eval("math.sin(90)"), 1e-9)
        assertEquals(90.0, eval("math.acos(0)"), 1e-9)
        assertEquals(0.21, eval("math.lerp(0.1, 0.32, 0.5)"), 1e-9)
        assertEquals(3.0, eval("math.floor(3.7)"), 1e-9)
        assertEquals(Math.PI, eval("math.pi"), 1e-9)
        val r = eval("math.random(-60, 60)")
        assertTrue(r >= -60 && r <= 60)
    }

    @Test
    fun `molang statements assign and return`() {
        val scope = MolangScope()
        assertEquals(6.0, eval("v.a = 2; v.b = v.a * 3; return v.b;", scope), 1e-9)
        assertEquals(2.0, scope.get("v.a"), 1e-9)
        assertEquals(0.0, eval("v.c = 4;", scope), 1e-9)
    }

    @Test
    fun `pack flash definition emits one camera facing particle`() {
        val def = loadPackDefinition("muzzle_flash")
        assertEquals(SnowstormDefinition.Material.ENERGY_SWIRL, def.material)
        assertEquals(ResourceLocation("tacz", "textures/particle/flash_strip.png"), def.texture)
        val emitter = SnowstormEmitter(def, Random(7))
        emitter.enableFirstPersonMode()
        emitter.setVariable("muzzle_scale", 1.0f)
        emitter.setEmitterTransform(Matrix4f().translation(0f, 0f, -1f), Matrix4f())
        emitter.tick(0f)
        assertEquals(1, emitter.particles.size)
        val p = emitter.particles[0]
        assertTrue(p.fpDetached)
        assertEquals(-1f, p.z, 1e-5f)
        assertEquals(0.45f, p.width, 1e-5f)
        // uv：(floor(r1*14)*64+256)/1152
        val expectedU = (Math.floor(p.random1 * 14.0) * 64 + 256).toFloat() / 1152f
        assertEquals(expectedU, p.u0, 1e-5f)
        assertEquals(1f, p.a, 1e-5f)
        // 寿命 0.02 秒
        emitter.tick(0.016f)
        assertEquals(1, emitter.particles.size)
        emitter.tick(0.016f)
        assertEquals(0, emitter.particles.size)
        assertFalse(emitter.isFinished)
        emitter.tick(0.2f)
        assertTrue(emitter.isFinished)
    }

    @Test
    fun `pack smoke definition delivers world particles with direction variables`() {
        val def = loadPackDefinition("muzzle_flash_smoke")
        assertEquals(SnowstormDefinition.Material.PARTICLES_ADD, def.material)
        assertTrue(def.particle.environmentLighting)
        val delivered = ArrayList<com.tacz.legacy.client.particle.snowstorm.SnowstormParticle>()
        val emitter = SnowstormEmitter(def, Random(3))
        emitter.enableFirstPersonMode()
        emitter.worldParticleSink = { delivered += it }
        emitter.setVariable("smoke_count", 8f)
        emitter.setVariable("smoke_vel", 1f)
        emitter.setVariable("smoke_size", 0f)
        // 单方向：正上方，角度模式关闭
        emitter.setVariable("smoke_dir_n", 1f)
        emitter.setVariable("smoke_spread", 0f)
        emitter.setVariable("smoke_angle_mode", 0f)
        emitter.setVariable("smoke_dir0_x", 0f)
        emitter.setVariable("smoke_dir0_y", 1f)
        emitter.setVariable("smoke_dir0_z", 0f)
        emitter.setEmitterTransform(Matrix4f(), Matrix4f().translation(10f, 0f, 0f))
        emitter.tick(0f)
        // 数量：8 * random(0.25, 1)
        assertTrue("count=${delivered.size}", delivered.size in 2..8)
        assertTrue(emitter.particles.isEmpty())
        for (p in delivered) {
            assertTrue(p.worldSpace)
            assertEquals(6f, p.vy, 1e-3f)
            assertEquals(0f, p.vx, 1e-3f)
            assertTrue(p.x > 9.5f && p.x < 10.5f)
            assertTrue(p.maxLifetime in 0.12f..0.25f)
        }
        // 世界粒子按 20 tick 更新：线性阻力 1.5 → 每 tick 速度 ×0.925
        val p = delivered[0]
        emitter.updateParticle(p, 0.05f)
        assertEquals(6f * 0.925f, p.vy, 1e-3f)
    }

    @Test
    fun `smoke without configured direction scatters uniformly`() {
        val def = loadPackDefinition("muzzle_flash_smoke")
        val delivered = ArrayList<com.tacz.legacy.client.particle.snowstorm.SnowstormParticle>()
        val emitter = SnowstormEmitter(def, Random(11))
        emitter.enableFirstPersonMode()
        emitter.worldParticleSink = { delivered += it }
        emitter.setEmitterTransform(Matrix4f(), Matrix4f())
        emitter.tick(0f)
        assertTrue(delivered.isNotEmpty())
        for (p in delivered) {
            val speed = Math.sqrt((p.vx * p.vx + p.vy * p.vy + p.vz * p.vz).toDouble())
            // v.smoke_vel 未设置 → 6
            assertEquals(6.0, speed, 1e-3)
        }
    }

    @Test
    fun `hex colors use bedrock argb order`() {
        val def = loadPackDefinition("muzzle_flash_smoke")
        val tint = def.particle.tinting as SnowstormDefinition.Tinting.Gradient
        val first = tint.colors[0].map { it.evaluate(MolangScope()) }
        assertEquals(0x8C / 255.0, first[0], 1e-6)
        assertEquals(0x80 / 255.0, first[3], 1e-6)
    }
}
