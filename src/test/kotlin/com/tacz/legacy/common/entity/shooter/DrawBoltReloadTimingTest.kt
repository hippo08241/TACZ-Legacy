package com.tacz.legacy.common.entity.shooter

import com.mojang.authlib.GameProfile
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.entity.ReloadState
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZPackAccumulator
import com.tacz.legacy.common.resource.TACZPackEntryType
import com.tacz.legacy.testsupport.TestPlayer
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumHand
import net.minecraft.util.ResourceLocation
import net.minecraft.world.World
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.UUID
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
    private class Rig(stack: ItemStack, val player: EntityPlayer = TestPlayer(TestWorld(remote = true))) {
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
            data.drawTimestamp = GunTime.nowMillis() - 10_000L
        }

        fun justShot() {
            data.shootTimestamp = GunTime.nowMillis() - data.baseTimestamp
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

    /** 单元测试不加载混入，换弹逻辑只需要知道“要消耗备弹” */
    private class SurvivalShooter(world: World) :
        EntityPlayer(world, GameProfile(UUID(0L, 1L), "tacz_shooter")),
        IGunOperator by Proxy.newProxyInstance(
            IGunOperator::class.java.classLoader, arrayOf(IGunOperator::class.java),
            { _, method, _ -> if (method.name == "needCheckAmmo") true else error(method.name) },
        ) as IGunOperator {
        override fun isSpectator(): Boolean = false
        override fun isCreative(): Boolean = false
    }

    /** 空仓换弹已经进行了 [elapsedMs]，备弹 [spare] 发（记在枪上的虚拟备弹） */
    private fun emptyReload(id: String, spare: Int, elapsedMs: Long): Rig {
        val stack = gun(id)
        LegacyItems.MODERN_KINETIC_GUN.setDummyAmmoAmount(stack, spare)
        val rig = Rig(stack, SurvivalShooter(TestWorld(remote = true)))
        rig.data.reloadStateType = ReloadState.StateType.EMPTY_RELOAD_FEEDING
        rig.data.reloadTimestamp = GunTime.nowMillis() - elapsedMs
        return rig
    }

    /** 弹匣、枪膛、备弹 */
    private fun Rig.rounds(): List<Int> = player.heldItemMainhand.let {
        val gun = LegacyItems.MODERN_KINETIC_GUN
        listOf(gun.getCurrentAmmoCount(it), if (gun.hasBulletInBarrel(it)) 1 else 0, gun.getDummyAmmoAmount(it))
    }

    @Test
    fun `shoot requests around the feed time load the magazine only once`() {
        // AWP 走默认逻辑（2.85 s 装弹、3.25 s 结束），M4A1 走 xmag_reload_logic 脚本（1.87 s、2.2 s）
        listOf(Triple("ai_awp", 2850L, listOf(4, 1, 55)), Triple("m4a1", 1870L, listOf(29, 1, 30))).forEach { (id, feedMs, loaded) ->
            val rig = emptyReload(id, spare = 60, elapsedMs = feedMs - 40L)
            fun ticksWithShootRequests() = repeat(3) {
                rig.reload.advanceWithinGrace()
                rig.reload.tickReload()
            }
            ticksWithShootRequests()
            Thread.sleep(60L)
            ticksWithShootRequests()
            assertTrue("$id 应仍在收尾", rig.data.reloadStateType.isReloading())
            assertEquals(id, loaded, rig.rounds())
        }
    }

    /** 연료형(화염방사기 등)도 탄창이 있다: 쏠 때는 탄창에서 쓰고, 재장전할 때 탄약 아이템 1개로 가득 채운다 */
    @Test
    fun `a fuel gun refills its magazine with a single ammo item`() {
        val before = TACZGunPackRuntimeRegistry.getSnapshot()
        try {
            TACZGunPackRuntimeRegistry.applyRemoteData(
                TACZPackAccumulator().apply {
                    accept(
                        TACZPackEntryType.GUN_DATA, ResourceLocation("tacz", "fuel_data"),
                        """{"ammo":"tacz:fuel","ammo_amount":100,"bolt":"open_bolt","reload":{"type":"fuel","feed":{"empty":1,"tactical":1},"cooldown":{"empty":2,"tactical":2}}}""",
                    )
                    accept(TACZPackEntryType.GUN_INDEX, ResourceLocation("tacz", "fuel_gun"), """{"data":"tacz:fuel_data","type":"mg","display":"tacz:d"}""")
                }.build(),
            )
            assertFalse(LegacyItems.MODERN_KINETIC_GUN.useInventoryAmmo(gun("fuel_gun")))

            val rig = emptyReload("fuel_gun", spare = 10, elapsedMs = 1100L)
            rig.reload.tickReload()
            assertEquals(listOf(100, 0, 9), rig.rounds())
        } finally {
            TACZGunPackRuntimeRegistry.clearRemoteData()
        }
        assertEquals(before, TACZGunPackRuntimeRegistry.getSnapshot())
    }

    @Test
    fun `a reload ending within the grace period counts as finished`() {
        val rig = emptyReload("ai_awp", spare = 60, elapsedMs = 2900L)
        rig.reload.tickReload()
        assertEquals(ReloadState.StateType.EMPTY_RELOAD_FINISHING, rig.data.reloadStateType)

        rig.data.reloadTimestamp = GunTime.nowMillis() - 3000L
        rig.reload.advanceWithinGrace()
        assertTrue("还差 0.25 s", rig.data.reloadStateType.isReloading())

        rig.data.reloadTimestamp = GunTime.nowMillis() - 3190L
        rig.reload.advanceWithinGrace()
        assertEquals(ReloadState.StateType.NOT_RELOADING, rig.data.reloadStateType)
        assertEquals(listOf(4, 1, 55), rig.rounds())
    }

    @Test
    fun `the grace period is granted only once per reload`() {
        val rig = emptyReload("ai_awp", spare = 60, elapsedMs = 2800L)
        val started = rig.data.reloadTimestamp
        // 提前完成装弹后，开始时间最多只提前一次
        repeat(5) { rig.reload.advanceWithinGrace() }
        assertEquals(ReloadState.StateType.EMPTY_RELOAD_FINISHING, rig.data.reloadStateType)
        assertEquals(started - LivingEntityShoot.SYNC_GRACE_MS, rig.data.reloadTimestamp)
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
