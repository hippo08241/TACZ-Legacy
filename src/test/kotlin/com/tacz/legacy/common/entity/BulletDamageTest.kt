package com.tacz.legacy.common.entity

import com.tacz.legacy.common.config.AdaptationBasis
import com.tacz.legacy.common.event.BulletKnockbackHandler
import com.tacz.legacy.testsupport.TestPlayer
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.init.Bootstrap
import net.minecraft.util.DamageSource
import net.minecraft.util.EntityDamageSourceIndirect
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.TextComponentTranslation
import net.minecraft.world.Explosion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/** 子弹伤害源、击退替换与靶车，与上游 tacz:bullet 伤害类型 / KnockbackChange / TargetMinecart 一致。 */
class BulletDamageTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    private val ammoId = ResourceLocation("tacz", "762x39")
    private val gunId = ResourceLocation("my-pack", "gun/ak47")
    private val type = BulletDamageSources.typeFor(ammoId, gunId, AdaptationBasis.AMMO)

    @Test
    fun `damage type name follows the adaptation basis`() {
        fun name(basis: AdaptationBasis, gunType: String?) = BulletDamageSources.typeFor(ammoId, gunId, basis) { gunType }
        assertEquals("tacz_bullet_tacz_762x39", name(AdaptationBasis.AMMO, "rifle"))
        assertEquals("tacz_bullet_type_rifle", name(AdaptationBasis.GUN_TYPE, "rifle"))
        assertEquals("tacz_bullet_gun_my_pack_gun_ak47", name(AdaptationBasis.GUN, "rifle"))
        // 枪包里找不到分类时按枪区分
        assertEquals("tacz_bullet_gun_my_pack_gun_ak47", name(AdaptationBasis.GUN_TYPE, null))
        assertEquals("tacz_bullet_gun_my_pack_gun_ak47", name(AdaptationBasis.GUN_TYPE, ""))
    }

    @Test
    fun `damage type stays per ammo for SRP adaptation but the death message is tacz bullet`() {
        val world = TestWorld()
        val owner = TestPlayer(world)
        val victim = TestPlayer(world)
        val bullet = EntityKineticBullet(world)
        val source = BulletDamageSources.create(type, bullet, owner, ignoreArmor = false, directFromOwner = false)

        assertEquals("tacz_bullet_tacz_762x39", source.damageType)
        assertTrue(source is EntityDamageSourceIndirect)
        assertSame(bullet, source.immediateSource)
        assertSame(owner, source.trueSource)
        // 上游子弹伤害不属于弹射物伤害：弹射物保护不减免
        assertFalse(source.isProjectile)
        assertFalse(source.isUnblockable)
        assertEquals(0.05f, source.hungerDamage, 0f)

        val message = source.getDeathMessage(victim) as TextComponentTranslation
        assertEquals("death.attack.tacz.bullet", message.key)
    }

    @Test
    fun `armor piercing part bypasses armor and teleport dodgers get a direct source`() {
        val world = TestWorld()
        val owner = TestPlayer(world)
        val bullet = EntityKineticBullet(world)

        val piercing = BulletDamageSources.create(type, bullet, owner, ignoreArmor = true, directFromOwner = false)
        assertTrue(piercing.isUnblockable)
        assertEquals(0.05f, piercing.hungerDamage, 0f)

        // 1.12 的末影人会躲开所有间接伤害，改用射手作为直接来源
        val direct = BulletDamageSources.create(type, bullet, owner, ignoreArmor = false, directFromOwner = true)
        assertFalse(direct is EntityDamageSourceIndirect)
        assertSame(owner, direct.immediateSource)
        assertEquals("tacz_bullet_tacz_762x39", direct.damageType)
    }

    @Test
    fun `void damage ignores invulnerability, creative mode and totems`() {
        val world = TestWorld()
        val owner = TestPlayer(world)
        val bullet = EntityKineticBullet(world)
        val victim = net.minecraft.entity.passive.EntityPig(world).apply { setEntityInvulnerable(true) }
        for (direct in listOf(false, true)) {
            val normal = BulletDamageSources.create(type, bullet, owner, ignoreArmor = false, directFromOwner = direct)
            assertTrue(victim.isEntityInvulnerable(normal))
            assertFalse(normal.canHarmInCreative())
            val void = BulletDamageSources.create(type, bullet, owner, ignoreArmor = false, directFromOwner = direct, ignoreInvulnerability = true)
            assertFalse(victim.isEntityInvulnerable(void))
            assertTrue(void.canHarmInCreative())
            assertEquals("tacz_bullet_tacz_762x39", void.damageType)
        }
    }

    @Test
    fun `bullet knockback replaces vanilla knockback and zero cancels it`() {
        assertNull("没有子弹在结算时不修改", BulletKnockbackHandler.replacementStrength(-1.0))
        assertEquals(0.0f, BulletKnockbackHandler.replacementStrength(0.0)!!, 0f)
        assertEquals(0.15f, BulletKnockbackHandler.replacementStrength(0.15)!!, 1e-6f)
    }

    @Test
    fun `bullets are not saved with the chunk`() {
        val bullet = EntityKineticBullet(TestWorld())
        assertFalse(bullet.writeToNBTOptional(net.minecraft.nbt.NBTTagCompound()))
        assertTrue(bullet.isImmuneToFire)
    }

    @Test
    fun `target minecart ignores explosions`() {
        val cart = TargetMinecartEntity(TestWorld())
        assertTrue(cart.isEntityInvulnerable(DamageSource.causeExplosionDamage(null as Explosion?)))
        assertFalse(cart.isEntityInvulnerable(DamageSource.GENERIC))
    }
}
