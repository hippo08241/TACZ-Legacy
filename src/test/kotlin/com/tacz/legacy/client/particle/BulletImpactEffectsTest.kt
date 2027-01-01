package com.tacz.legacy.client.particle

import com.google.gson.Gson
import com.tacz.legacy.client.resource.pojo.display.ammo.HitSurfaceParticle
import com.tacz.legacy.common.foundation.LegacyParticleNames
import net.minecraft.util.EnumFacing
import net.minecraft.util.EnumParticleTypes
import net.minecraft.util.math.Vec3d
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class BulletImpactEffectsTest {
    private val gson = Gson()

    @Test
    fun `modern particle ids map to legacy types`() {
        assertEquals(EnumParticleTypes.CLOUD, LegacyParticleNames.resolve("minecraft:cloud")?.type)
        assertEquals(EnumParticleTypes.END_ROD, LegacyParticleNames.resolve("minecraft:end_rod")?.type)
        assertEquals(EnumParticleTypes.CLOUD, LegacyParticleNames.resolve("minecraft:campfire_cosy_smoke")?.type)
        assertEquals(EnumParticleTypes.TOWN_AURA, LegacyParticleNames.resolve("mycelium")?.type)
        assertEquals(EnumParticleTypes.SMOKE_NORMAL, LegacyParticleNames.resolve("smoke")?.type)
        // 1.12 原名也认
        assertEquals(EnumParticleTypes.TOWN_AURA, LegacyParticleNames.resolve("townaura")?.type)
        val block = LegacyParticleNames.resolve("minecraft:block stone")
        assertEquals(EnumParticleTypes.BLOCK_CRACK, block?.type)
        assertEquals(LegacyParticleNames.Kind.BLOCK_STATE, block?.kind)
        assertNull(LegacyParticleNames.resolve("othermod:sparkles"))
        assertNull(LegacyParticleNames.resolve("minecraft:item"))
        assertNull(LegacyParticleNames.resolve(" "))
    }

    @Test
    fun `hit surface particle count range and clamps follow upstream`() {
        val particle = gson.fromJson(
            """{"name":"minecraft:cloud","count":5,"count_range":[1,3],"life_time":500,"spread_angle":120,"normal_speed":9}""",
            HitSurfaceParticle::class.java,
        )
        assertEquals(1, particle.countMin)
        assertEquals(3, particle.countMax)
        assertEquals(200, particle.lifeTime)
        assertEquals(89f, particle.spreadAngle, 1e-6f)
        assertEquals(2f, particle.normalSpeed, 1e-6f)
        val random = Random(5)
        repeat(50) {
            val count = HitSurfaceParticleSpawner.randomCount(random, particle)
            assertTrue(count in 1..3)
        }
        val single = gson.fromJson("""{"name":"minecraft:cloud","count":4}""", HitSurfaceParticle::class.java)
        assertEquals(4, HitSurfaceParticleSpawner.randomCount(random, single))
    }

    @Test
    fun `velocity cone points away from the hit face`() {
        val random = Random(9)
        repeat(100) {
            val v = HitSurfaceParticleSpawner.randomVelocity(random, EnumFacing.UP, 0.14f, 0f, 30f)
            assertEquals(0.14, v.length(), 1e-6)
            assertTrue("y=${v.y}", v.y > 0.0)
        }
        val east = HitSurfaceParticleSpawner.randomVelocity(Random(1), EnumFacing.EAST, 0.2f, 0f, 0f)
        assertEquals(0.2, east.x, 1e-6)
    }

    @Test
    fun `random position is offset along the face normal`() {
        val pos = HitSurfaceParticleSpawner.randomPosition(Random(2), Vec3d(1.0, 2.0, 3.0), EnumFacing.NORTH, 0.03f, 0f)
        assertEquals(1.0, pos.x, 1e-9)
        assertEquals(2.97, pos.z, 1e-9)
    }
}
