package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.api.entity.ReloadState
import com.tacz.legacy.testsupport.TestPlayer
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.entity.SharedMonsterAttributes
import net.minecraft.entity.monster.EntityZombie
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
import java.util.UUID
import java.util.function.Supplier

/** 冲刺计时与持枪移速，与上游 LivingEntityAim.tickSprint / LivingEntitySpeedModifier 一致。 */
class SprintAndSpeedTest {
    companion object {
        private lateinit var gameDir: File
        private val WEIGHT_UUID = UUID.fromString("2CB6F5AD-C6D2-9D29-4E84-0856ACD47CDB")
        private val EXTRA_UUID = UUID.fromString("4D5696AE-A7C5-C59C-80E9-2A2DC8373C46")

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gameDir = Files.createTempDirectory("tacz-sprint-speed").toFile()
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

    private fun ak47(): ItemStack = ItemStack(LegacyItems.MODERN_KINETIC_GUN).also {
        LegacyItems.MODERN_KINETIC_GUN.setGunId(it, ResourceLocation("tacz", "ak47"))
    }

    @Test
    fun `sprint time grows to the gun's own sprint_time and ignores sneaking`() {
        val player = TestPlayer(TestWorld())
        val data = ShooterDataHolder()
        val stack = ak47()
        data.currentGunItem = Supplier { stack }
        val sprint = LivingEntitySprint(player, data)

        player.isSprinting = true
        data.sprintTimestamp = com.tacz.legacy.common.foundation.GunTime.nowMillis() - 5_000L
        sprint.tickSprint()
        // AK47 sprint_time = 0.2（原来所有枪都是 0.3）
        assertEquals(0.2f, data.sprintTimeS, 1e-4f)

        // 潜行时不算冲刺，计时回落
        player.isSneaking = true
        data.sprintTimestamp = com.tacz.legacy.common.foundation.GunTime.nowMillis() - 5_000L
        sprint.tickSprint()
        assertEquals(0f, data.sprintTimeS, 1e-4f)
    }

    @Test
    fun `aiming or reloading (except finishing) cancels sprinting`() {
        val player = TestPlayer(TestWorld())
        val data = ShooterDataHolder()
        val stack = ak47()
        data.currentGunItem = Supplier { stack }
        val sprint = LivingEntitySprint(player, data)

        data.isAiming = true
        assertTrue(sprint.shouldBlockSprint())
        data.isAiming = false
        data.reloadStateType = ReloadState.StateType.TACTICAL_RELOAD_FEEDING
        assertTrue(sprint.shouldBlockSprint())
        data.reloadStateType = ReloadState.StateType.TACTICAL_RELOAD_FINISHING
        assertFalse(sprint.shouldBlockSprint())

        data.reloadStateType = ReloadState.StateType.EMPTY_RELOAD_FEEDING
        player.isSprinting = true
        sprint.tickSprint()
        assertFalse(player.isSprinting)
    }

    @Test
    fun `holding a gun applies weight and movement_speed modifiers`() {
        val player = TestPlayer(TestWorld())
        val data = ShooterDataHolder()
        player.setHeldItem(EnumHand.MAIN_HAND, ak47())
        val attribute = player.getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED)

        LivingEntitySpeedModifier.update(player, data)
        // 重量 3.5 × 默认 WeightSpeedMultiplier
        assertEquals(-3.5 * LegacyConfigManager.server.weightSpeedMultiplier, attribute.getModifier(WEIGHT_UUID)!!.amount, 1e-6)
        assertEquals(1, attribute.getModifier(WEIGHT_UUID)!!.operation)
        assertEquals(0.0, attribute.getModifier(EXTRA_UUID)!!.amount, 1e-6)

        data.isAiming = true
        LivingEntitySpeedModifier.update(player, data)
        assertEquals(-0.2, attribute.getModifier(EXTRA_UUID)!!.amount, 1e-6)
        assertEquals(2, attribute.getModifier(EXTRA_UUID)!!.operation)

        data.reloadStateType = ReloadState.StateType.TACTICAL_RELOAD_FEEDING
        LivingEntitySpeedModifier.update(player, data)
        assertEquals(-0.15, attribute.getModifier(EXTRA_UUID)!!.amount, 1e-6)

        player.setHeldItem(EnumHand.MAIN_HAND, ItemStack.EMPTY)
        LivingEntitySpeedModifier.update(player, data)
        assertNull(attribute.getModifier(WEIGHT_UUID))
        assertNull(attribute.getModifier(EXTRA_UUID))
    }

    @Test
    fun `mobs recompute the modifiers when their state changes and every 10 ticks`() {
        val mob = EntityZombie(TestWorld())
        val data = ShooterDataHolder()
        mob.setHeldItem(EnumHand.MAIN_HAND, ak47())
        mob.ticksExisted = 1 - mob.entityId
        val attribute = mob.getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED)

        LivingEntitySpeedModifier.update(mob, data)
        assertEquals(0.0, attribute.getModifier(EXTRA_UUID)!!.amount, 1e-6)
        data.isAiming = true
        LivingEntitySpeedModifier.update(mob, data)
        assertEquals(-0.2, attribute.getModifier(EXTRA_UUID)!!.amount, 1e-6)

        // 다른 원인으로 사라진 값은 다음 10번째 틱에 돌아온다
        attribute.removeModifier(WEIGHT_UUID)
        for (tick in 2..9) {
            mob.ticksExisted = tick - mob.entityId
            LivingEntitySpeedModifier.update(mob, data)
            assertNull(attribute.getModifier(WEIGHT_UUID))
        }
        mob.ticksExisted = 10 - mob.entityId
        LivingEntitySpeedModifier.update(mob, data)
        assertEquals(-3.5 * LegacyConfigManager.server.weightSpeedMultiplier, attribute.getModifier(WEIGHT_UUID)!!.amount, 1e-6)

        // 총을 내려놓으면 바로 사라진다
        mob.ticksExisted = 11 - mob.entityId
        mob.setHeldItem(EnumHand.MAIN_HAND, ItemStack.EMPTY)
        LivingEntitySpeedModifier.update(mob, data)
        assertNull(attribute.getModifier(WEIGHT_UUID))
        assertNull(attribute.getModifier(EXTRA_UUID))
    }
}
