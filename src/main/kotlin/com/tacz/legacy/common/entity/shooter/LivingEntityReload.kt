package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.entity.ReloadState
import com.tacz.legacy.api.event.GunFinishReloadEvent
import com.tacz.legacy.api.event.GunReloadEvent
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageGunFinishReload
import com.tacz.legacy.common.network.message.event.ServerMessageReload
import com.tacz.legacy.common.resource.BoltType
import com.tacz.legacy.common.resource.GunCombatData
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.relauncher.Side
import org.luaj.vm2.lib.jse.CoerceJavaToLua


/**
 * 服务端换弹逻辑。与上游 TACZ LivingEntityReload 行为一致。
 * 支持脚本 hook：start_reload / tick_reload / interrupt_reload。
 */
public class LivingEntityReload(
    private val shooter: EntityLivingBase,
    private val data: ShooterDataHolder,
    private val draw: LivingEntityDrawGun,
    private val shoot: LivingEntityShoot,
) {
    /** 本次换弹的开始时间已经提前过（[advanceWithinGrace]），每次换弹只提前一次 */
    private var graceApplied: Boolean = false

    /**
     * 发起换弹操作。
     */
    public fun reload() {
        val held = data.heldGun() ?: return
        val currentGunItem = held.stack
        val iGun = held.iGun
        val gunData = held.gunData

        // 背包直读的枪不换弹
        if (iGun.useInventoryAmmo(currentGunItem)) return
        // 已经在换弹中
        if (data.reloadStateType.isReloading()) return
        // 服务端与射击相同，给出 SYNC_GRACE_MS 的宽限：客户端按本地计时判定冷却/切枪完成后发出请求，
        // 服务端的计时晚于客户端开始，否则会拒绝客户端已经开始的换弹
        val grace = if (shooter.world.isRemote) 0L else LivingEntityShoot.SYNC_GRACE_MS
        // 正在射击冷却
        if (shoot.getShootCoolDown() > grace && !Tweaks.gun { reloadWhileShooting }) return
        // 还没有完成切枪
        if (draw.getDrawCoolDown() > grace) return
        // 在拉栓
        if (data.isBolting) return
        // 弹药检查（上游 needCheckAmmo && !canReload）：创造模式不检查，因此满弹也能换弹
        if (IGunOperator.fromLivingEntity(shooter).needCheckAmmo() && !canReload(iGun, currentGunItem, gunData)) return

        val logicalSide = if (shooter.world.isRemote) Side.CLIENT else Side.SERVER
        val reloadEvent = GunReloadEvent(shooter, currentGunItem, logicalSide)
        if (MinecraftForge.EVENT_BUS.post(reloadEvent)) return

        if (!shooter.world.isRemote) {
            TACZNetworkHandler.sendToTrackingEntity(ServerMessageReload(shooter.entityId, currentGunItem), shooter)
        }

        // 判定空仓换弹 vs 战术换弹
        val hasBulletInBarrel = iGun.hasBulletInBarrel(currentGunItem) && gunData.boltType != BoltType.OPEN_BOLT
        val ammoCount = iGun.getCurrentAmmoCount(currentGunItem) + if (hasBulletInBarrel) 1 else 0
        if (ammoCount <= 0) {
            data.reloadStateType = ReloadState.StateType.EMPTY_RELOAD_FEEDING
        } else {
            data.reloadStateType = ReloadState.StateType.TACTICAL_RELOAD_FEEDING
        }
        data.reloadTimestamp = GunTime.nowMillis()
        graceApplied = false

        // 脚本 hook: start_reload（脚本出错时按默认逻辑允许换弹）
        val startFunc = GunScriptHooks.find(gunData, "start_reload")
        if (startFunc != null) {
            val api = TACZGunScriptAPI.create(shooter, data, currentGunItem)
            val shouldProceed = GunScriptHooks.run(gunData, "start_reload", { true }) {
                startFunc.call(CoerceJavaToLua.coerce(api)).checkboolean()
            }
            if (!shouldProceed) {
                data.reloadStateType = ReloadState.StateType.NOT_RELOADING
                data.reloadTimestamp = -1L
                return
            }
        }
        // 无脚本时，默认允许换弹（startReload 等价 return true）
        if (gunData.forceAimExitOnReload) {
            data.isAiming = false
        }
    }

    /** 与上游 AbstractGunItem.canReload 一致：只比较弹匣弹药数，不看膛内弹 */
    private fun canReload(iGun: IGun, stack: ItemStack, gunData: GunCombatData): Boolean {
        if (iGun.getCurrentAmmoCount(stack) >= LegacyGunRefitRuntime.computeAmmoCapacity(stack)) return false
        if (iGun.useInventoryAmmo(stack)) return false
        if (gunData.isReloadInfinite) return true
        if (iGun.useDummyAmmo(stack)) return iGun.getDummyAmmoAmount(stack) > 0
        return iGun.hasInventoryAmmo(shooter, stack, true)
    }

    /**
     * 服务端 tick：检查换弹阶段转移和完成。
     * 如果脚本定义了 tick_reload，用脚本返回的 (stateType, countDown) 推进状态机。
     * 否则用默认 timer 逻辑。
     */
    public fun tickReload() {
        if (data.reloadTimestamp == -1L) return
        val held = data.heldGun() ?: return
        val gunData = held.gunData
        val api = TACZGunScriptAPI.create(shooter, data, held.stack)

        val tickFunc = GunScriptHooks.find(gunData, "tick_reload")
        val result: ReloadState = if (tickFunc != null) {
            GunScriptHooks.run(gunData, "tick_reload", { defaultTickReload(api, gunData) }) {
                val varargs = tickFunc.invoke(CoerceJavaToLua.coerce(api))
                val typeOrdinal = varargs.arg(1).checkint()
                val countDown = varargs.arg(2).checklong()
                // 脚本返回非法的状态序号时视为结束换弹，而不是抛出越界异常
                val stateType = ReloadState.StateType.values().getOrElse(typeOrdinal) { ReloadState.StateType.NOT_RELOADING }
                ReloadState(stateType, countDown)
            }
        } else {
            defaultTickReload(api, gunData)
        }

        val finishedReload = data.reloadStateType.isReloading() && !result.stateType.isReloading() && !held.stack.isEmpty
        data.reloadStateType = result.stateType
        if (!result.stateType.isReloading()) {
            data.reloadTimestamp = -1L
        }
        // 状态更新后再通知监听器（上游 GunFinishReloadEvent，默认换弹与脚本换弹共用）；客户端通过同步消息得知
        if (finishedReload && !shooter.world.isRemote) {
            MinecraftForge.EVENT_BUS.post(GunFinishReloadEvent(shooter, held.stack, Side.SERVER))
            TACZNetworkHandler.sendToTrackingEntityAndSelf(ServerMessageGunFinishReload(shooter.entityId, held.stack), shooter)
        }
    }

    /**
     * 服务端处理玩家的射击请求前调用（移植版专用）：以 [LivingEntityShoot.SYNC_GRACE_MS] 的提前量推进一次换弹，
     * 在宽限时间内即可结束时视为已经结束。
     *
     * 客户端在本地独立计时，服务端收到请求后的下一个 tick 才开始计时，总是晚一点结束；不处理的话，客户端已经播放开火动画，
     * 服务端却以 IS_RELOADING 拒绝，出现“只有动画没有子弹”的幽灵射击。
     */
    public fun advanceWithinGrace() {
        if (!data.reloadStateType.isReloading() || data.reloadTimestamp <= 0L) return
        if (graceApplied) {
            tickReload()
            return
        }
        val previousType = data.reloadStateType
        val originalTimestamp = data.reloadTimestamp
        data.reloadTimestamp = originalTimestamp - LivingEntityShoot.SYNC_GRACE_MS
        tickReload()
        if (!data.reloadStateType.isReloading()) return
        if (data.reloadStateType == previousType) {
            data.reloadTimestamp = originalTimestamp
        } else {
            // 已经提前装弹：时间也必须保持提前。改回去的话，下一 tick 会退回装弹阶段并再装一次，白白损失子弹
            graceApplied = true
        }
    }

    /**
     * 打断换弹（上游 LivingEntityReload.cancelReload）：只调用枪械脚本的 interrupt_reload，
     * 由脚本决定何时结束（逐发装填的霰弹枪等会在当前这发装完后停下）。没有该函数的枪不会被打断。
     * 客户端开火或疾跑时会请求打断换弹。
     */
    public fun cancelReload() {
        if (!data.reloadStateType.isReloading()) return
        if (data.currentGunItem == null) return
        val held = data.heldGun() ?: return
        val interruptFunc = GunScriptHooks.find(held.gunData, "interrupt_reload") ?: return
        val api = TACZGunScriptAPI.create(shooter, data, held.stack)
        GunScriptHooks.run(held.gunData, "interrupt_reload", {}) {
            interruptFunc.call(CoerceJavaToLua.coerce(api))
        }
    }

    /**
     * 立即结束换弹（移植版专用）：先调用 interrupt_reload，再把状态强制改为未换弹并停止客户端换弹动画。
     * 用于服务端拒绝了客户端先行开始的换弹等需要立刻撤销的情况。
     */
    public fun forceCancelReload(): Boolean {
        if (!data.reloadStateType.isReloading()) return false
        if (data.currentGunItem == null) return false
        cancelReload()
        data.reloadStateType = ReloadState.StateType.NOT_RELOADING
        data.reloadTimestamp = -1L
        ReloadCancelNotifier.notifyCancelled(shooter)
        return true
    }

    public fun getReloadState(): ReloadState {
        val countDown = if (data.reloadTimestamp > 0) {
            data.reloadTimestamp + getExpectedReloadLength() - GunTime.nowMillis()
        } else {
            ReloadState.NOT_RELOADING_COUNTDOWN
        }
        return ReloadState(data.reloadStateType, countDown.coerceAtLeast(ReloadState.NOT_RELOADING_COUNTDOWN))
    }

    /**
     * 换弹总时长。与 [defaultTickReload] 一致：cooldown（finishing）时间是从换弹开始计算的累计时间，
     * 而不是 feeding 之后的额外时间，因此总时长取两者较大值（原实现将两者相加，倒计时偏长）。
     */
    private fun getExpectedReloadLength(): Long {
        val gunData = data.heldGun()?.gunData ?: return 0L
        val seconds = when (data.reloadStateType) {
            ReloadState.StateType.EMPTY_RELOAD_FEEDING,
            ReloadState.StateType.EMPTY_RELOAD_FINISHING ->
                maxOf(gunData.emptyReloadFeedingTimeS, gunData.emptyReloadFinishingTimeS)
            ReloadState.StateType.TACTICAL_RELOAD_FEEDING,
            ReloadState.StateType.TACTICAL_RELOAD_FINISHING ->
                maxOf(gunData.reloadFeedingTimeS, gunData.reloadFinishingTimeS)
            else -> 0f
        }
        return (seconds * 1000).toLong()
    }

    // =====================================================================
    // 默认换弹逻辑（无脚本时使用）— 与上游 defaultTickReload 对齐
    // =====================================================================

    private fun defaultTickReload(api: TACZGunScriptAPI, gunData: GunCombatData): ReloadState {
        val oldStateType = ReloadState.StateType.values()[api.getReloadStateType()]
        val progressTime = api.getReloadTime()
        var stateType: ReloadState.StateType
        var countDown: Long

        if (oldStateType.isReloadingEmpty()) {
            val feedTime = (gunData.emptyReloadFeedingTimeS * 1000).toLong()
            val finishingTime = (gunData.emptyReloadFinishingTimeS * 1000).toLong()
            if (progressTime < feedTime) {
                stateType = ReloadState.StateType.EMPTY_RELOAD_FEEDING
                countDown = feedTime - progressTime
            } else if (progressTime < finishingTime) {
                stateType = ReloadState.StateType.EMPTY_RELOAD_FINISHING
                countDown = finishingTime - progressTime
            } else {
                stateType = ReloadState.StateType.NOT_RELOADING
                countDown = ReloadState.NOT_RELOADING_COUNTDOWN
            }
        } else if (oldStateType.isReloadingTactical()) {
            val feedTime = (gunData.reloadFeedingTimeS * 1000).toLong()
            val finishingTime = (gunData.reloadFinishingTimeS * 1000).toLong()
            if (progressTime < feedTime) {
                stateType = ReloadState.StateType.TACTICAL_RELOAD_FEEDING
                countDown = feedTime - progressTime
            } else if (progressTime < finishingTime) {
                stateType = ReloadState.StateType.TACTICAL_RELOAD_FINISHING
                countDown = finishingTime - progressTime
            } else {
                stateType = ReloadState.StateType.NOT_RELOADING
                countDown = ReloadState.NOT_RELOADING_COUNTDOWN
            }
        } else {
            stateType = ReloadState.StateType.NOT_RELOADING
            countDown = ReloadState.NOT_RELOADING_COUNTDOWN
        }

        // feeding -> finishing 阶段转换时执行补弹
        if (oldStateType == ReloadState.StateType.EMPTY_RELOAD_FEEDING && oldStateType != stateType) {
            defaultReloadFinishing(api, gunData, isTactical = false)
        }
        if (oldStateType == ReloadState.StateType.TACTICAL_RELOAD_FEEDING && oldStateType != stateType) {
            defaultReloadFinishing(api, gunData, isTactical = true)
        }

        return ReloadState(stateType, countDown)
    }

    /**
     * 默认补弹逻辑 — 与上游 defaultReloadFinishing 对齐。
     * 在 feeding → finishing 转换时调用：消耗背包弹药并注入弹匣。
     */
    private fun defaultReloadFinishing(api: TACZGunScriptAPI, gunData: GunCombatData, isTactical: Boolean) {
        val needAmmoCount = api.getNeededAmmoAmount()
        // 上游：创造模式与无限备弹都不消耗（原实现把无限备弹当成“需要消耗”，背包没弹时换弹装不进子弹）
        val needConsumeAmmo = api.isReloadingNeedConsumeAmmo()

        // 根据供弹类型补弹（上游 MAGAZINE / FUEL 两种路径，其余类型没有默认补弹）
        when (gunData.reloadType.lowercase()) {
            "magazine" -> if (needConsumeAmmo) {
                api.putAmmoInMagazine(api.consumeAmmoFromPlayer(needAmmoCount))
            } else {
                api.putAmmoInMagazine(needAmmoCount)
            }
            // 燃料供弹：消耗一个弹药物品即补满
            "fuel" -> if (needConsumeAmmo) {
                api.putAmmoInMagazine(needAmmoCount * api.consumeAmmoFromPlayer(1))
            } else {
                api.putAmmoInMagazine(needAmmoCount)
            }
            else -> Unit
        }

        // 非战术换弹：从弹匣取 1 颗放入枪膛
        val boltType = gunData.boltType
        if (!isTactical && (boltType == BoltType.MANUAL_ACTION || boltType == BoltType.CLOSED_BOLT)) {
            val removed = api.removeAmmoFromMagazine(1)
            if (removed != 0) {
                api.setAmmoInBarrel(true)
            }
        }
    }
}
