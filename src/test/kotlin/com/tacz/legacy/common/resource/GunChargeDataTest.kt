package com.tacz.legacy.common.resource

import com.google.gson.JsonParser
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.client.gameplay.LegacyClientShootCoordinator
import com.tacz.legacy.common.entity.shooter.LivingEntityDrawGun
import com.tacz.legacy.common.entity.shooter.LivingEntityShoot
import com.tacz.legacy.common.entity.shooter.ShooterDataHolder
import com.tacz.legacy.testsupport.TestPlayer
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.init.Bootstrap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/** 上游 1.2.0 蓄力：枪械数据 charging、客户端蓄力状态机、服务端进度校验。 */
class GunChargeDataTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    private fun parse(json: String): Map<FireMode, GunChargeData> =
        GunChargeData.parseMap(JsonParser().parse(json).asJsonObject)

    @Test
    fun parsesPerFireModeWithDefaults() {
        val map = parse("""{"semi": {"type": "hold", "fire_threshold": 0.8}, "auto": {}, "bogus": {}}""")
        assertEquals(setOf(FireMode.SEMI, FireMode.AUTO), map.keys)
        val semi = map.getValue(FireMode.SEMI)
        assertEquals(GunChargeType.HOLD, semi.type)
        assertEquals(0.8f, semi.fireThreshold, 0f)
        assertEquals(0.2f, semi.increasePerTick, 0f)
        assertEquals(0.5f, semi.decreasePerTick, 0f)
        assertEquals(0.0f, semi.decreaseOnFire, 0f)
        assertEquals(1.0f, semi.maxCharge, 0f)
        assertTrue(semi.chargeDuringCooldown)
        assertEquals(GunChargeType.AUTO, map.getValue(FireMode.AUTO).type)
        assertTrue(GunChargeData.parseMap(null).isEmpty())
    }

    private val coordinator = LegacyClientShootCoordinator

    /** 连续按住 n tick，返回每 tick 的 (进度, 是否开火) */
    private fun hold(data: GunChargeData, ticks: Int, start: Float = 0f, want: Boolean = true): List<LegacyClientShootCoordinator.ChargeStep> {
        var progress = start
        return (0 until ticks).map {
            coordinator.stepCharge(data, progress, want, canCharge = true, canChargeDuringCooldown = true).also { progress = it.progress }
        }
    }

    @Test
    fun autoFiresWhenFull() {
        val data = GunChargeData(type = GunChargeType.AUTO, increasePerTick = 0.25f)
        val steps = hold(data, 4)
        assertEquals(listOf(false, false, false, true), steps.map { it.fire })
        assertTrue(steps.all { it.charging })
        // 松开后衰减
        val released = coordinator.stepCharge(data, 0.75f, false, canCharge = true, canChargeDuringCooldown = true)
        assertEquals(0.25f, released.progress, 1e-6f)
        assertFalse(released.charging)
        assertFalse(released.fire)
    }

    @Test
    fun holdFiresOnReleaseAboveThreshold() {
        val data = GunChargeData(type = GunChargeType.HOLD, increasePerTick = 0.2f, fireThreshold = 0.6f)
        val steps = hold(data, 3)
        assertTrue(steps.none { it.fire })
        // 0.6 达到阈值：松开开火，进度不变
        val release = coordinator.stepCharge(data, steps.last().progress, false, canCharge = true, canChargeDuringCooldown = true)
        assertTrue(release.fire)
        assertEquals(steps.last().progress, release.progress, 0f)
        // 阈值以下松开：不开火并衰减
        val early = coordinator.stepCharge(data, 0.4f, false, canCharge = true, canChargeDuringCooldown = true)
        assertFalse(early.fire)
        assertEquals(0f, early.progress, 0f)
    }

    @Test
    fun delayKeepsChargingAfterRelease() {
        val data = GunChargeData(type = GunChargeType.DELAY, increasePerTick = 0.5f)
        val first = coordinator.stepCharge(data, 0f, true, canCharge = true, canChargeDuringCooldown = true)
        assertEquals(0.5f, first.progress, 0f)
        // 松开扳机，进度 > 0 时继续蓄力直到开火
        val second = coordinator.stepCharge(data, first.progress, false, canCharge = true, canChargeDuringCooldown = true)
        assertEquals(1.0f, second.progress, 0f)
        assertTrue(second.fire)
    }

    @Test
    fun blockedChargeDecays() {
        val data = GunChargeData(type = GunChargeType.AUTO)
        val step = coordinator.stepCharge(data, 0.8f, true, canCharge = false, canChargeDuringCooldown = true)
        assertEquals(0.3f, step.progress, 1e-6f)
        assertFalse(step.charging)
    }

    @Test
    fun chargeAfterFire() {
        assertEquals(0f, coordinator.chargeAfterFire(GunChargeData(type = GunChargeType.DELAY), 1f), 0f)
        assertEquals(0.6f, coordinator.chargeAfterFire(GunChargeData(type = GunChargeType.HOLD, decreaseOnFire = 0.4f), 1f), 1e-6f)
        assertEquals(0.7f, coordinator.chargeAfterFire(null, 0.7f), 0f)
    }

    private fun shoot(data: ShooterDataHolder): LivingEntityShoot {
        val player = TestPlayer(TestWorld(false))
        return LivingEntityShoot(player, data, LivingEntityDrawGun(player, data))
    }

    @Test
    fun serverRejectsUnreasonableChargeProgress() {
        val data = ShooterDataHolder()
        val shoot = shoot(data)
        // 第一次创建测试玩家较慢，创建后再设时间戳。切枪 200 ms = 4 tick，加 4 tick 余量最多 8 * 0.1
        data.drawTimestamp = com.tacz.legacy.common.foundation.GunTime.nowMillis() - 200L
        val charge = GunChargeData(increasePerTick = 0.1f, fireThreshold = 0.3f, maxCharge = 1f)
        assertTrue(shoot.isChargeProgressReasonable(charge, 0.5f))
        assertFalse(shoot.isChargeProgressReasonable(charge, 0.95f))
        assertFalse(shoot.isChargeProgressReasonable(charge, 0.2f)) // 低于开火阈值
        assertFalse(shoot.isChargeProgressReasonable(charge, Float.NaN))
        // 没有蓄力配置时只接受 0
        assertTrue(shoot.isChargeProgressReasonable(null, 0f))
        assertFalse(shoot.isChargeProgressReasonable(null, 0.5f))
    }

    @Test
    fun gunDataWithoutChargingHasNoChargeData() {
        val data = GunDataAccessor.getGunData(net.minecraft.util.ResourceLocation("tacz", "definitely_missing"))
        assertNull(data?.getChargeData(FireMode.AUTO))
    }
}
