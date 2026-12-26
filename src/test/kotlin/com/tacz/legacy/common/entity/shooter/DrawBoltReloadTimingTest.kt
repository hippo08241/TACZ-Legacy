package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.api.entity.ReloadState
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.DefaultGunPackExporter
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.function.Supplier

/** 切枪（收枪时间）、拉栓、换弹、瞄准的开始条件，与上游 LivingEntityDrawGun / Bolt / Reload / Aim 一致。 */
class DrawBoltReloadTimingTest {
    companion object {
        private lateinit var gameDir: File

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gameDir = Files.createTempDirectory("tacz-draw-timing").toFile()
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

    private fun gun(id: String): ItemStack = ItemStack(LegacyItems.MODERN_KINETIC_GUN).also {
        LegacyItems.MODERN_KINETIC_GUN.setGunId(it, ResourceLocation("tacz", id))
    }

    /** 客户端世界：不发网络包，宽限为 0 */
    private class Rig(stack: ItemStack) {
        val player = TestPlayer(TestWorld(remote = true))
        val data = ShooterDataHolder()
        val draw = LivingEntityDrawGun(player, data)
        val shoot = LivingEntityShoot(player, data, draw)
        val bolt = LivingEntityBolt(player, data, draw, shoot)
        val reload = LivingEntityReload(player, data, draw, shoot)
        val aim = LivingEntityAim(player, data, draw)

        init {
            hold(stack)
        }

        fun hold(stack: ItemStack) {
            player.setHeldItem(EnumHand.MAIN_HAND, stack)
            draw.draw(Supplier { player.heldItemMainhand })
        }

        /** 让上一次 draw 发生在很久以前（抬枪已完成） */
        fun finishDraw() {
            data.drawTimestamp = com.tacz.legacy.common.foundation.GunTime.nowMillis() - 10_000L
        }

        fun justShot() {
            data.shootTimestamp = com.tacz.legacy.common.foundation.GunTime.nowMillis() - data.baseTimestamp
        }
    }

    @Test
    fun `switching guns adds the previous gun's put_away_time to the draw cooldown`() {
        val rig = Rig(gun("ak47"))
        rig.finishDraw()
        assertEquals(0L, rig.draw.getDrawCoolDown())

        // AK47 put_away 0.57 s + M4A1 draw 0.3 s（原来 initialData 重置了 drawTimestamp，只剩 0.3 s）
        rig.hold(gun("m4a1"))
        val coolDown = rig.draw.getDrawCoolDown()
        assertTrue("cooldown=$coolDown", coolDown in 840L..870L)
    }

    @Test
    fun `holstering to a non-gun item keeps the put-away pending for the next draw`() {
        val rig = Rig(gun("ak47"))
        rig.finishDraw()

        rig.player.setHeldItem(EnumHand.MAIN_HAND, ItemStack.EMPTY)
        rig.draw.holster()
        assertNull(rig.data.currentGunItem)
        assertNull(rig.data.drawnGunSignature)
        assertEquals(0f, rig.data.currentPutAwayTimeS, 0f)

        // 收枪还没结束就切回枪械：抬枪要等 AK47 收枪完成
        rig.hold(gun("m4a1"))
        val coolDown = rig.draw.getDrawCoolDown()
        assertTrue("cooldown=$coolDown", coolDown in 840L..870L)
    }

    @Test
    fun `bolt waits for the shoot cooldown`() {
        val awp = gun("ai_awp")
        LegacyItems.MODERN_KINETIC_GUN.setCurrentAmmoCount(awp, 3)
        LegacyItems.MODERN_KINETIC_GUN.setBulletInBarrel(awp, false)
        val rig = Rig(awp)
        rig.finishDraw()

        rig.justShot()
        assertTrue(rig.shoot.getShootCoolDown() > 0L)
        rig.bolt.bolt()
        assertFalse("射击冷却中不能拉栓", rig.data.isBolting)

        rig.data.shootTimestamp = -10_000L
        rig.bolt.bolt()
        assertTrue(rig.data.isBolting)
    }

    @Test
    fun `bolt refuses an empty magazine`() {
        val awp = gun("ai_awp")
        LegacyItems.MODERN_KINETIC_GUN.setCurrentAmmoCount(awp, 0)
        LegacyItems.MODERN_KINETIC_GUN.setBulletInBarrel(awp, false)
        val rig = Rig(awp)
        rig.finishDraw()
        rig.bolt.bolt()
        assertFalse(rig.data.isBolting)
    }

    @Test
    fun `reload is refused during the shoot cooldown`() {
        val ak = gun("ak47")
        LegacyItems.MODERN_KINETIC_GUN.setCurrentAmmoCount(ak, 5)
        val rig = Rig(ak)
        rig.finishDraw()
        rig.justShot()
        rig.reload.reload()
        assertEquals(ReloadState.StateType.NOT_RELOADING, rig.data.reloadStateType)
    }

    @Test
    fun `aiming is allowed while drawing and bolting`() {
        val rig = Rig(gun("ak47"))
        assertTrue(rig.draw.getDrawCoolDown() > 0L)
        rig.aim.aim(true)
        assertTrue(rig.data.isAiming)

        rig.aim.aim(false)
        rig.data.isBolting = true
        rig.aim.aim(true)
        assertTrue(rig.data.isAiming)
    }
}
