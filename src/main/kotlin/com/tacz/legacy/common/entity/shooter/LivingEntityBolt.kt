package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.resource.BoltType
import com.tacz.legacy.common.resource.GunCombatData
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import org.luaj.vm2.lib.jse.CoerceJavaToLua

/**
 * 服务端拉栓逻辑。与上游 TACZ LivingEntityBolt 行为一致。
 * 支持脚本 hook：start_bolt / tick_bolt。
 */
public class LivingEntityBolt(
    private val shooter: EntityLivingBase,
    private val data: ShooterDataHolder,
    private val draw: LivingEntityDrawGun,
    private val shoot: LivingEntityShoot,
) {
    /**
     * 执行拉栓操作。
     */
    public fun bolt() {
        val held = data.heldGun() ?: return
        val currentGunItem = held.stack
        val iGun = held.iGun
        val gunData = held.gunData

        // 只有手动拉栓的枪需要拉栓。NPC 每 tick 都会调用，所以先做便宜的检查
        if (gunData.boltType != BoltType.MANUAL_ACTION) return
        // 射击冷却中不能拉栓（上游 bolt 的第一个检查）。服务端与切枪相同给出 SYNC_GRACE_MS 的宽限，
        // 避免客户端按本地计时开始拉栓、服务端因时间基准误差拒绝而导致客户端一直停在拉栓状态
        val grace = if (shooter.world.isRemote) 0L else LivingEntityShoot.SYNC_GRACE_MS
        if (shoot.getShootCoolDown() > grace) return
        // 正在换弹
        if (data.reloadStateType.isReloading()) return
        // 正在切枪
        if (draw.getDrawCoolDown() > grace) return
        // 已在拉栓
        if (data.isBolting) return
        // 已有膛内弹
        if (iGun.hasBulletInBarrel(currentGunItem)) return
        // 没弹药可上：背包直读看背包，否则看弹匣
        if (noAmmo(iGun, currentGunItem)) return

        data.boltTimestamp = GunTime.nowMillis()

        // 脚本 hook: start_bolt → 返回 boolean（是否开始拉栓）
        val startFunc = GunScriptHooks.find(gunData, "start_bolt")
        if (startFunc != null) {
            val api = TACZGunScriptAPI.create(shooter, data, currentGunItem)
            data.isBolting = GunScriptHooks.run(gunData, "start_bolt", { true }) {
                startFunc.call(CoerceJavaToLua.coerce(api)).checkboolean()
            }
        } else {
            data.isBolting = true
        }
        if (data.isBolting && gunData.forceAimExitOnBolt) {
            data.isAiming = false
        }
    }

    private fun noAmmo(iGun: IGun, stack: ItemStack): Boolean {
        return if (iGun.useInventoryAmmo(stack)) {
            !iGun.hasInventoryAmmo(shooter, stack, IGunOperator.fromLivingEntity(shooter).needCheckAmmo())
        } else {
            iGun.getCurrentAmmoCount(stack) < 1
        }
    }

    /**
     * 每 tick 检查拉栓是否完成。
     */
    public fun tickBolt() {
        if (!data.isBolting) return
        val held = data.heldGun() ?: run { data.isBolting = false; return }
        val gunData = held.gunData
        val api = TACZGunScriptAPI.create(shooter, data, held.stack)

        val tickFunc = GunScriptHooks.find(gunData, "tick_bolt")
        data.isBolting = if (tickFunc != null) {
            GunScriptHooks.run(gunData, "tick_bolt", { defaultTickBolt(api, gunData) }) {
                tickFunc.call(CoerceJavaToLua.coerce(api)).checkboolean()
            }
        } else {
            defaultTickBolt(api, gunData)
        }
    }

    /**
     * 默认拉栓逻辑 — 与上游 defaultTickBolt 对齐。
     */
    private fun defaultTickBolt(api: TACZGunScriptAPI, gunData: GunCombatData): Boolean {
        val boltActionTime = (gunData.boltActionTimeS * 1000).toLong()
        val rawFeedTime = gunData.boltFeedTimeS
        val boltFeedTime = if (rawFeedTime < 0) boltActionTime else (rawFeedTime * 1000).toLong()

        if (api.getBoltTime() < boltFeedTime) {
            return true
        }

        // feed 时间已到：如果膛内无弹，从弹匣/背包取 1 颗上膛
        if (!api.hasAmmoInBarrel()) {
            if (api.useInventoryAmmo()) {
                if (api.consumeAmmoFromPlayer(1) == 1) {
                    api.setAmmoInBarrel(true)
                }
            } else if (api.removeAmmoFromMagazine(1) != 0) {
                api.setAmmoInBarrel(true)
            }
        }

        return api.getBoltTime() < boltActionTime
    }
}
