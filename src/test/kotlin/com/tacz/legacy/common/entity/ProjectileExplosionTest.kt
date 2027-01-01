package com.tacz.legacy.common.entity

import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.entity.item.EntityItem
import net.minecraft.entity.passive.EntityPig
import net.minecraft.init.Bootstrap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.BeforeClass
import org.junit.Test

/** 弹药爆炸的距离衰减，与上游 ProjectileExplosion 一致（原来按两倍半径衰减）。 */
class ProjectileExplosionTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    private val world = TestWorld()
    private val exploder = EntityKineticBullet(world)

    private fun explosion(radius: Float) = LegacyProjectileExplosion(
        world = world, owner = null, exploder = exploder, centerX = 0.0, centerY = 64.0, centerZ = 0.0,
        damagePower = 120f, radius = radius, applyKnockback = true, causesFire = false, damagesTerrain = false, adaptationName = "test",
    )

    private fun pigAt(x: Double): EntityPig = EntityPig(world).also {
        it.setPosition(x, 64.0, 0.0)
        it.lastTickPosX = it.posX
        it.lastTickPosY = it.posY
        it.lastTickPosZ = it.posZ
    }

    @Test
    fun `living entities are measured from the closest visible point of their hitbox`() {
        val explosion = explosion(3f)
        val pig = pigAt(2.0)
        val hit = explosion.measure(pig, 6.0)
        assertNotNull(hit)
        // 最近的采样点：x = 2 − 半宽 的面中心（高度在猪的中间，离爆心高半个身高）
        val nearX = 2.0 - pig.width / 2.0
        val nearY = pig.height / 2.0
        assertEquals(Math.sqrt(nearX * nearX + nearY * nearY) / 3.0, hit!!.strength, 1e-6)
        assertEquals(1.0, hit.dirX, 0.2)
    }

    @Test
    fun `damage reaches zero at the radius instead of twice the radius`() {
        val explosion = explosion(3f)
        // 最近点约 3.55 格：原来（两倍半径）还有约 40% 伤害，上游已经在范围外
        assertNull(explosion.measure(pigAt(4.0), 6.0))
    }

    @Test
    fun `non living entities use their position distance`() {
        val explosion = explosion(4f)
        val item = EntityItem(world, 2.0, 64.0, 0.0)
        val hit = explosion.measure(item, 8.0)
        assertEquals(0.5, hit!!.strength, 1e-9)
    }

    @Test
    fun `delay seconds become ticks like upstream`() {
        assertEquals(4, EntityKineticBullet.delayTicks(0.2f))
        assertEquals(1, EntityKineticBullet.delayTicks(0.01f))
        assertEquals(Int.MAX_VALUE, EntityKineticBullet.delayTicks(-1f))
    }
}
