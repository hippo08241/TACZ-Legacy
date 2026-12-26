package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.api.entity.ReloadState
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.GunPropertyCache
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.testsupport.TestPlayer
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumHand
import net.minecraft.util.ResourceLocation
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.function.Supplier

/** 1.2.0 新增的 recoil_push、force_aim_exit_on_reload/_bolt、按数量卸弹（脚本 unloadAmmo）。 */
class GunPack120FeaturesTest {
    companion object {
        private lateinit var gameDir: File

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gameDir = Files.createTempDirectory("tacz-120-features").toFile()
            TACZGunPackRuntimeRegistry.clearForTests()
            DefaultGunPackExporter.exportIfNeeded(gameDir)
        }

        @JvmStatic
        @AfterClass
        fun tearDown() {
            TACZGunPackRuntimeRegistry.clearForTests()
            gameDir.deleteRecursively()
        }
    }

    private val gunItem = LegacyItems.MODERN_KINETIC_GUN

    private fun gun(id: String, vararg attachments: String): ItemStack = ItemStack(gunItem).also { stack ->
        gunItem.setGunId(stack, ResourceLocation("tacz", id))
        for (attachmentId in attachments) {
            val attachment = ItemStack(LegacyItems.ATTACHMENT)
            LegacyItems.ATTACHMENT.setAttachmentId(attachment, ResourceLocation("tacz", attachmentId))
            gunItem.installAttachment(stack, attachment)
        }
    }

    @Test
    fun `recoil_push comes from the gun or is replaced by an attachment`() {
        val m95 = GunPropertyCache.of(gun("m95"))!!.recoilPush
        assertNotNull(m95)
        assertEquals(0.05, m95!!.finalStrength(onGround = true, sneaking = false, crawling = false, bulletAmount = 1), 1e-9)
        assertEquals(0.25, m95.finalStrength(onGround = false, sneaking = false, crawling = false, bulletAmount = 1), 1e-9)
        assertEquals(0.025, m95.finalStrength(onGround = true, sneaking = true, crawling = false, bulletAmount = 1), 1e-9)
        assertEquals(0.0, m95.finalStrength(onGround = true, sneaking = false, crawling = true, bulletAmount = 1), 1e-9)

        // AK47 里的 recoil_push 只是注释
        assertNull(GunPropertyCache.of(gun("ak47"))!!.recoilPush)

        // 双管短枪 + 超压弹：每颗弹丸 × 0.35
        val dbShort = GunPropertyCache.of(gun("db_short", "ammo_mod_overpressure_recoil"))!!.recoilPush!!
        assertEquals(0.02 * 16 * 0.35, dbShort.finalStrength(onGround = true, sneaking = false, crawling = false, bulletAmount = 16), 1e-9)
        // 上限 4
        assertEquals(4.0, dbShort.copy(airStrength = 3.0).finalStrength(onGround = false, sneaking = false, crawling = false, bulletAmount = 16), 1e-9)
    }

    @Test
    fun `force_aim_exit_on_reload blocks aiming while reloading`() {
        val m1897 = GunDataAccessor.getGunData(ResourceLocation("tacz", "m1897"))!!
        assertTrue(m1897.forceAimExitOnReload)
        assertFalse(GunDataAccessor.getGunData(ResourceLocation("tacz", "ak47"))!!.forceAimExitOnReload)

        val player = TestPlayer(TestWorld(remote = true))
        player.setHeldItem(EnumHand.MAIN_HAND, gun("m1897"))
        val data = ShooterDataHolder()
        data.currentGunItem = Supplier { player.heldItemMainhand }
        val aim = LivingEntityAim(player, data, LivingEntityDrawGun(player, data))

        aim.aim(true)
        assertTrue(data.isAiming)
        data.reloadStateType = ReloadState.StateType.TACTICAL_RELOAD_FEEDING
        aim.tickAimingProgress()
        assertFalse("换弹开始后每 tick 取消瞄准", data.isAiming)
        aim.aim(true)
        assertFalse(data.isAiming)

        data.reloadStateType = ReloadState.StateType.NOT_RELOADING
        aim.aim(true)
        assertTrue(data.isAiming)
    }

    @Test
    fun `unloadAmmo can unload part of the magazine and keep the chambered round`() {
        val player = TestPlayer(TestWorld(remote = false))
        val stack = gun("ak47")
        gunItem.setCurrentAmmoCount(stack, 5)
        gunItem.setBulletInBarrel(stack, true)
        val gunData = GunDataAccessor.getGunData(ResourceLocation("tacz", "ak47"))!!

        val unloaded = LivingEntityUnload.unloadAmmo(player, stack, gunItem, gunData, unloadBarrel = false, amount = 2, needCheckAmmo = false)
        assertEquals(2, unloaded)
        assertEquals(3, gunItem.getCurrentAmmoCount(stack))
        assertTrue(gunItem.hasBulletInBarrel(stack))

        // 退回背包
        val returned = LivingEntityUnload.unloadAmmo(player, stack, gunItem, gunData, unloadBarrel = true, amount = -1, needCheckAmmo = true)
        assertEquals(4, returned)
        assertEquals(0, gunItem.getCurrentAmmoCount(stack))
        assertFalse(gunItem.hasBulletInBarrel(stack))
        val ammoInInventory = player.inventory.mainInventory.filter { it.item === LegacyItems.AMMO }.sumOf { it.count }
        assertEquals(4, ammoInInventory)
    }

    @Test
    fun `unloadAmmo rejects invalid amounts and client calls`() {
        val stack = gun("ak47")
        gunItem.setCurrentAmmoCount(stack, 5)
        val gunData = GunDataAccessor.getGunData(ResourceLocation("tacz", "ak47"))!!
        val server = TestPlayer(TestWorld(remote = false))
        assertEquals(0, LivingEntityUnload.unloadAmmo(server, stack, gunItem, gunData, false, -2, needCheckAmmo = false))
        val client = TestPlayer(TestWorld(remote = true))
        assertEquals(0, LivingEntityUnload.unloadAmmo(client, stack, gunItem, gunData, false, 1, needCheckAmmo = false))
        assertEquals(5, gunItem.getCurrentAmmoCount(stack))
    }
}
