package com.tacz.legacy.addon

import com.tacz.legacy.addon.mobgun.MobGuns
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.entity.monster.EntityZombie
import net.minecraft.entity.passive.EntityCow
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumHand
import net.minecraft.util.ResourceLocation
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MobGunsTest {
    private val config get() = MobGuns.config
    private lateinit var zombie: EntityZombie

    @Before
    fun setup() {
        Bootstrap.register()
        reset()
        zombie = EntityZombie(TestWorld())
    }

    @After
    fun reset() {
        config.enabled = true
        config.endlessAmmo = true
        config.pickUpGuns = false
        config.excludedEntities = emptyList()
    }

    private fun gun(ammo: Int): ItemStack = ItemStack(LegacyItems.MODERN_KINETIC_GUN).also {
        LegacyItems.MODERN_KINETIC_GUN.setGunId(it, ResourceLocation("tacz", "ak47"))
        LegacyItems.MODERN_KINETIC_GUN.setCurrentAmmoCount(it, ammo)
    }

    @Test
    fun `only mobs with a gun in the main hand can use it`() {
        assertFalse(MobGuns.canUseGun(zombie))
        zombie.setHeldItem(EnumHand.OFF_HAND, gun(30))
        assertFalse(MobGuns.canUseGun(zombie))
        zombie.setHeldItem(EnumHand.MAIN_HAND, gun(0))
        assertTrue(MobGuns.canUseGun(zombie))
        config.enabled = false
        assertFalse(MobGuns.canUseGun(zombie))
    }

    @Test
    fun `without endless ammo a mob uses the gun until it is empty`() {
        config.endlessAmmo = false
        assertFalse(MobGuns.hasEndlessAmmo(zombie))
        zombie.setHeldItem(EnumHand.MAIN_HAND, gun(1))
        assertTrue(MobGuns.canUseGun(zombie))
        zombie.setHeldItem(EnumHand.MAIN_HAND, gun(0))
        assertFalse(MobGuns.canUseGun(zombie))
    }

    @Test
    fun `excluded mobs never use guns`() {
        config.excludedEntities = listOf("minecraft:zombie")
        zombie.setHeldItem(EnumHand.MAIN_HAND, gun(30))
        assertFalse(MobGuns.canUseGun(zombie))
        val cow = EntityCow(zombie.world)
        cow.setHeldItem(EnumHand.MAIN_HAND, gun(30))
        assertTrue(MobGuns.canUseGun(cow))
    }

    @Test
    fun `mobs leave guns on the ground unless allowed`() {
        assertFalse(MobGuns.mayPickUp(zombie, gun(30)))
        assertTrue(MobGuns.mayPickUp(zombie, ItemStack(Items.IRON_SWORD)))
        config.pickUpGuns = true
        assertTrue(MobGuns.mayPickUp(zombie, gun(30)))
        config.pickUpGuns = false
        // 에드온을 끄면 바닐라와 같다
        config.enabled = false
        assertTrue(MobGuns.mayPickUp(zombie, gun(30)))
    }
}
