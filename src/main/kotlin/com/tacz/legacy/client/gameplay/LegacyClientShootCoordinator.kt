package com.tacz.legacy.client.gameplay

import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.entity.ShootResult
import com.tacz.legacy.api.event.GunFireEvent
import com.tacz.legacy.api.event.GunFirePostEvent
import com.tacz.legacy.api.event.GunShootEvent
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.client.animation.statemachine.GunAnimationConstant
import com.tacz.legacy.client.event.FirstPersonRenderGunEvent
import com.tacz.legacy.client.event.TACZCameraRecoilHandler
import com.tacz.legacy.client.resource.GunDisplayInstance
import com.tacz.legacy.client.sound.TACZClientGunSoundCoordinator
import com.tacz.legacy.common.foundation.FocusedSmokeRuntime
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerShoot
import com.tacz.legacy.common.resource.BoltType
import com.tacz.legacy.common.resource.GunChargeData
import com.tacz.legacy.common.resource.GunChargeType
import com.tacz.legacy.common.resource.GunCombatData
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.GunPropertyCache
import com.tacz.legacy.common.resource.TACZGunSoundRouting
import com.tacz.legacy.sound.SoundManager
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.item.ItemStack
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.relauncher.Side
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * 客户端射击请求协调器，对齐上游 LocalPlayerShoot。
 *
 * 客户端只负责本地门禁、冷却预测、动画与发包，不在本地真实执行 operator.shoot() 来修改弹药/膛内状态。
 *
 * 与上游一致，射击冷却剩余不足 1 tick（50 ms）时就接受请求，并在冷却恰好结束的时刻由调度线程开火：
 * 射速不再被客户端 tick 量化成 50 ms 的整数倍。点射的后续几发由同一个定时任务按点射间隔播放，
 * 次数不超过剩余弹药数。调度线程只负责计时，发包、读取玩家/ItemStack 和播放效果都回到客户端主线程。
 */
internal object LegacyClientShootCoordinator {
    @Volatile private var clientShootTimestampMs: Long = -1L
    @Volatile private var clientLastShootTimestampMs: Long = -1L

    /** 上一次请求的第一发是否已经执行（上游 isShootRecorded）。未执行前不接受新的射击请求。 */
    @Volatile private var isShootRecorded: Boolean = true

    /** 切枪、重置时间戳、换世界时递增，旧的定时任务看到不一致就自行停止（上游 GunTime.epoch）。 */
    private val generation = AtomicLong()

    private val scheduledExecutor = Executors.newScheduledThreadPool(1) { runnable ->
        Thread(runnable, "TACZ-ClientShootScheduler").also { it.isDaemon = true }
    }
    private val shootFutures: MutableSet<ScheduledFuture<*>> = ConcurrentHashMap.newKeySet()

    internal fun resetTiming() {
        generation.incrementAndGet()
        cancelShootFutures()
        isShootRecorded = true
        clientShootTimestampMs = -1L
        clientLastShootTimestampMs = -1L
    }

    /** 蓄力进度（上游 LocalPlayerDataHolder.chargeProgress），单位与枪械数据的 increase_per_tick 相同 */
    @JvmStatic
    var chargeProgress: Float = 0f
        private set

    /** 本 tick 是否在蓄力（上游 isCharging）。蓄力期间不能换弹、拉栓、检视、近战、切换开火模式、卸弹 */
    @JvmStatic
    var isCharging: Boolean = false
        private set

    /** 切枪、重生、开始换弹/卸弹时清空蓄力（上游 LocalPlayerDraw.resetData 等） */
    internal fun resetCharge() {
        chargeProgress = 0f
        isCharging = false
    }

    /**
     * 每个客户端 tick 调用一次（上游 LocalPlayerShoot.chargeShoot）。
     * @param wantCharge 本 tick 是否想蓄力/开火（按住开火键，且非连发时上一发不是这次按下打出的）
     * @return 是否应该在本 tick 尝试开火。没有蓄力配置的开火模式直接返回 [wantCharge]
     */
    internal fun chargeShoot(player: EntityPlayerSP, operator: IGunOperator, wantCharge: Boolean): Boolean {
        isCharging = false
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: run { chargeProgress = 0f; return false }
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(stack)) ?: run { chargeProgress = 0f; return false }
        val display = LegacyClientGunAnimationDriver.resolveDisplayInstance(stack) ?: run { chargeProgress = 0f; return false }
        val chargeData = gunData.getChargeData(iGun.getFireMode(stack)) ?: run {
            chargeProgress = 0f
            return wantCharge
        }
        val canChargeDuringCooldown = chargeData.chargeDuringCooldown ||
            getClientShootCoolDown(stack, iGun, gunData) < SCHEDULE_WINDOW_MS
        val canCharge = canChargeDuringCooldown &&
            preCheck(player, operator, stack, iGun, gunData, display, playDrySound = wantCharge) == null
        val step = stepCharge(chargeData, chargeProgress, wantCharge, canCharge, canChargeDuringCooldown)
        chargeProgress = step.progress
        isCharging = step.charging
        return step.fire
    }

    internal data class ChargeStep(val progress: Float, val charging: Boolean, val fire: Boolean)

    /** 蓄力状态机的一步（上游 chargeShoot 的三种蓄力方式），不读写任何全局状态 */
    internal fun stepCharge(
        chargeData: GunChargeData,
        progress: Float,
        wantCharge: Boolean,
        canCharge: Boolean,
        canChargeDuringCooldown: Boolean,
    ): ChargeStep {
        fun increased() = minOf(progress + chargeData.increasePerTick, chargeData.maxCharge)
        fun decreased() = maxOf(progress - chargeData.decreasePerTick, 0f)
        return when (chargeData.type) {
            GunChargeType.AUTO -> if (wantCharge && canCharge) {
                val next = increased()
                ChargeStep(next, charging = true, fire = next >= chargeData.maxCharge)
            } else {
                ChargeStep(decreased(), charging = false, fire = false)
            }
            GunChargeType.HOLD -> if (wantCharge && canCharge) {
                ChargeStep(increased(), charging = true, fire = false)
            } else if (canChargeDuringCooldown && progress >= chargeData.fireThreshold) {
                // 松开扳机且蓄力达到阈值：开火，进度保持到开火后再按 decrease_on_fire 扣除
                ChargeStep(progress, charging = false, fire = true)
            } else {
                ChargeStep(decreased(), charging = false, fire = false)
            }
            GunChargeType.DELAY -> if ((wantCharge || progress > 0f) && canCharge) {
                val next = increased()
                ChargeStep(next, charging = true, fire = next >= chargeData.maxCharge)
            } else {
                ChargeStep(decreased(), charging = false, fire = false)
            }
        }
    }

    /** 开火后的蓄力进度：delay 清零，其余扣除 decrease_on_fire（上游 shoot 末尾） */
    internal fun chargeAfterFire(chargeData: GunChargeData?, progress: Float): Float = when {
        chargeData == null -> progress
        chargeData.type == GunChargeType.DELAY -> 0f
        else -> maxOf(0f, progress - chargeData.decreaseOnFire)
    }

    private fun cancelShootFutures() {
        shootFutures.forEach { it.cancel(false) }
        shootFutures.clear()
    }

    @Volatile private var clientClickButtonTimestampMs: Long = -1L

    /** 点击界面按钮后 [BUTTON_CLICK_GUARD_MS] 内不开火，防止点按钮的那一下被当成开火 */
    internal fun onGuiButtonClicked() {
        clientClickButtonTimestampMs = GunTime.nowMillis()
    }

    /** 距离客户端上一次开火不足 [windowMs]（上游换弹前的 GunTime.isWithin(clientShootTimestamp, 100)） */
    internal fun isWithinLastShot(windowMs: Long): Boolean = isWithin(clientShootTimestampMs, windowMs, GunTime.nowMillis())

    internal fun isWithin(timestampMs: Long, windowMs: Long, nowMs: Long): Boolean {
        if (timestampMs < 0L || windowMs <= 0L) return false
        val elapsed = nowMs - timestampMs
        return elapsed in 0 until windowMs
    }

    /** 已经接受、但第一发还没有执行的射击请求。期间与上游射击状态锁一样，不允许换弹、检视等操作。 */
    internal fun isShotPending(): Boolean = !isShootRecorded

    /** 还有没播放完的射击任务（含点射的后续几发），上游用它阻止卸弹。 */
    internal fun hasPendingShoot(): Boolean {
        shootFutures.removeIf { it.isDone }
        return shootFutures.isNotEmpty()
    }

    /**
     * 脚本通过 adjustClientShootInterval 调整射击冷却时间戳。
     * 正值表示推迟下次射击 (增加冷却)，负值表示提前 (减少冷却)。
     */
    @JvmStatic
    public fun adjustClientShootTimestamp(alpha: Long) {
        if (clientShootTimestampMs > 0L) {
            clientShootTimestampMs += alpha
        }
    }

    /**
     * 返回客户端上一次射击的绝对系统时间戳（毫秒），用于状态机脚本。
     * 对应上游 LocalPlayerDataHolder.clientLastShootTimestamp。
     */
    @JvmStatic
    public fun getClientLastShootTimestampMs(): Long = clientLastShootTimestampMs

    /**
     * @param pitch 发给服务端的俯仰角；null 时使用实际开火时刻的玩家视角
     * @param yaw 发给服务端的偏航角；null 时使用实际开火时刻的玩家视角
     */
    internal fun attemptShoot(
        player: EntityPlayerSP,
        operator: IGunOperator,
        pitch: Float? = null,
        yaw: Float? = null,
        triggerAnimation: Boolean = true,
    ): ShootResult {
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: return ShootResult.NOT_GUN
        val gunId = iGun.getGunId(stack)
        val gunData = GunDataAccessor.getGunData(gunId) ?: return ShootResult.ID_NOT_EXIST
        val display = LegacyClientGunAnimationDriver.resolveDisplayInstance(stack)
        val coolDown = getClientShootCoolDown(stack, iGun, gunData)

        // 上一次请求的第一发还没执行，等它执行后再接受新的请求
        if (!isShootRecorded) return ShootResult.COOL_DOWN
        // 冷却剩余 1 tick（50 ms）及以上时不接受；不足 1 tick 的部分交给调度线程精确等待
        if (coolDown >= SCHEDULE_WINDOW_MS) return ShootResult.COOL_DOWN

        preCheck(player, operator, stack, iGun, gunData, display, playDrySound = true)?.let { return it }
        if (operator.getSynSprintTime() > 0f) return ShootResult.IS_SPRINTING

        val shootEvent = GunShootEvent(player, stack, Side.CLIENT)
        if (MinecraftForge.EVENT_BUS.post(shootEvent)) return ShootResult.FORGE_EVENT_CANCEL

        isShootRecorded = false
        val finalChargeProgress = chargeProgress
        doShoot(player, operator, stack, iGun, gunData, display, coolDown, pitch, yaw, triggerAnimation, finalChargeProgress)
        chargeProgress = chargeAfterFire(gunData.getChargeData(iGun.getFireMode(stack)), chargeProgress)
        return ShootResult.SUCCESS
    }

    /** 上游 LocalPlayerShoot.preCheck：换弹/切枪/拉栓/近战/弹药/过热/膛内子弹。 */
    private fun preCheck(
        player: EntityPlayerSP,
        operator: IGunOperator,
        stack: ItemStack,
        iGun: IGun,
        gunData: GunCombatData,
        display: GunDisplayInstance?,
        playDrySound: Boolean,
    ): ShootResult? {
        if (isWithin(clientClickButtonTimestampMs, BUTTON_CLICK_GUARD_MS, GunTime.nowMillis())) return ShootResult.COOL_DOWN
        if (operator.getSynReloadState().stateType.isReloading()) return ShootResult.IS_RELOADING
        if (operator.getSynDrawCoolDown() != 0L || LegacyClientPlayerGunBridge.isDrawPending(player)) return ShootResult.IS_DRAWING
        if (operator.getSynIsBolting()) return ShootResult.IS_BOLTING
        if (operator.getSynMeleeCoolDown() != 0L) return ShootResult.IS_MELEE

        val boltType = gunData.boltType
        val useInventoryAmmo = iGun.useInventoryAmmo(stack)
        val hasAmmoInBarrel = iGun.hasBulletInBarrel(stack) && boltType != BoltType.OPEN_BOLT
        val hasInventoryAmmo = iGun.hasInventoryAmmo(player, stack, operator.needCheckAmmo()) || hasAmmoInBarrel
        val ammoCount = iGun.getCurrentAmmoCount(stack) + (if (hasAmmoInBarrel) 1 else 0)
        val noAmmo = (useInventoryAmmo && !hasInventoryAmmo) || (!useInventoryAmmo && ammoCount < 1)
        if (noAmmo) {
            if (playDrySound) TACZClientGunSoundCoordinator.playDryFireSound(player, display)
            return ShootResult.NO_AMMO
        }
        if (gunData.hasHeatData && iGun.isOverheatLocked(stack)) {
            if (playDrySound) TACZClientGunSoundCoordinator.playDryFireSound(player, display)
            return ShootResult.OVERHEATED
        }
        if (boltType == BoltType.MANUAL_ACTION && !hasAmmoInBarrel) return ShootResult.NEED_BOLT
        return null
    }

    /**
     * 上游 doShoot：delay 毫秒后执行第一发（记录时间戳并通知服务端），点射时再按点射间隔播放后续几发。
     * 服务端由 BurstFireTaskScheduler 生成点射的实际子弹，这里只播放客户端效果。
     */
    private fun doShoot(
        player: EntityPlayerSP,
        operator: IGunOperator,
        stack: ItemStack,
        iGun: IGun,
        gunData: GunCombatData,
        display: GunDisplayInstance?,
        delay: Long,
        pitch: Float?,
        yaw: Float?,
        triggerAnimation: Boolean,
        chargeProgress: Float,
    ) {
        val burst = iGun.getFireMode(stack) == FireMode.BURST
        val hasAmmoInBarrel = iGun.hasBulletInBarrel(stack) && gunData.boltType != BoltType.OPEN_BOLT
        val barrelAmmo = if (hasAmmoInBarrel) 1 else 0
        // 余弹数：点射的后续几发不超过剩余弹药（上游 maxCount = min(ammoCount, burstCount)）
        val ammoCount = when {
            !operator.consumesAmmoOrNot() -> Int.MAX_VALUE
            iGun.useInventoryAmmo(stack) -> LegacyRuntimeTooltipSupport.countInventoryAmmo(player, stack) + barrelAmmo
            else -> iGun.getCurrentAmmoCount(stack) + barrelAmmo
        }
        val plan = planShots(burst, gunData.burstCount, gunData.getBurstShootIntervalMs(), ammoCount)
        val period = plan.periodMs
        val maxCount = plan.count
        val useSilence = TACZGunSoundRouting.resolveNearbyFireSoundProfile(stack).useSilenceSound
        val gunId = iGun.getGunId(stack).toString()
        val mc = Minecraft.getMinecraft()
        val expectedGeneration = generation.get()
        val count = AtomicInteger(0)
        val futureRef = AtomicReference<ScheduledFuture<*>>()
        val stop = {
            futureRef.get()?.let {
                it.cancel(false)
                shootFutures.remove(it)
            }
        }
        // 预约后、开火前切换了快捷栏（切枪检测要到下一次客户端 tick 才发生）时放弃这次预约，
        // 否则会在服务端已经开始切枪后才发出射击请求
        val slot = player.inventory.currentItem
        val isStale = {
            generation.get() != expectedGeneration || mc.player !== player || player.inventory.currentItem != slot
        }

        val future = scheduledExecutor.scheduleAtFixedRate({
            if (isStale()) {
                stop()
                return@scheduleAtFixedRate
            }
            // 单人游戏暂停时不计时（上游 GunTime.shouldTick）
            if (mc.isGamePaused) {
                return@scheduleAtFixedRate
            }
            val index = count.get()
            if (index == 0) {
                // 允许下一次射击检测
                isShootRecorded = true
            }
            if (index >= maxCount || player.isDead) {
                stop()
                return@scheduleAtFixedRate
            }
            var timestamp = -1L
            if (index == 0) {
                timestamp = GunTime.nowMillis()
                clientLastShootTimestampMs = clientShootTimestampMs
                clientShootTimestampMs = timestamp
            }
            mc.addScheduledTask {
                if (isStale()) {
                    return@addScheduledTask
                }
                if (index == 0) {
                    sendShoot(player, operator, timestamp, pitch, yaw, chargeProgress)
                } else if (gunData.hasHeatData && iGun.isOverheatLocked(stack)) {
                    // 点射中途过热：停止后续几发
                    stop()
                    return@addScheduledTask
                }
                playFireEffects(player, stack, gunData, display, gunId, useSilence, triggerAnimation, if (index == 0) "attempt" else "burst")
            }
            if (count.incrementAndGet() >= maxCount) {
                stop()
            }
        }, delay, period, TimeUnit.MILLISECONDS)
        futureRef.set(future)
        if (!future.isDone) {
            shootFutures.add(future)
        }
    }

    private fun sendShoot(player: EntityPlayerSP, operator: IGunOperator, timestamp: Long, pitch: Float?, yaw: Float?, chargeProgress: Float) {
        val holder = operator.getDataHolder()
        val relativeTimestamp = timestamp - holder.baseTimestamp
        holder.lastShootTimestamp = holder.shootTimestamp
        holder.shootTimestamp = relativeTimestamp
        TACZNetworkHandler.sendToServer(
            ClientMessagePlayerShoot(pitch ?: player.rotationPitch, yaw ?: player.rotationYaw, relativeTimestamp, chargeProgress),
        )
    }

    /** 每一发的本地效果：开火事件、动画、声音、开火后事件、后坐力。 */
    private fun playFireEffects(
        player: EntityPlayerSP,
        stack: ItemStack,
        gunData: GunCombatData,
        display: GunDisplayInstance?,
        gunId: String,
        useSilence: Boolean,
        triggerAnimation: Boolean,
        phase: String,
    ) {
        if (MinecraftForge.EVENT_BUS.post(GunFireEvent(player, stack, Side.CLIENT))) {
            return
        }
        val animationTriggered = triggerAnimation &&
            LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_SHOOT)
        logFocusedSmokeShootTrigger(gunId, display, animationTriggered, phase)
        // 开火打断检视音效
        TACZClientGunSoundCoordinator.stopPlayGunSound(display, SoundManager.INSPECT_SOUND)
        if (useSilence) {
            TACZClientGunSoundCoordinator.playSilenceSound(player, display, gunData)
        } else {
            TACZClientGunSoundCoordinator.playShootSound(player, display, gunData)
        }
        MinecraftForge.EVENT_BUS.post(GunFirePostEvent(player, stack, Side.CLIENT))
        FirstPersonRenderGunEvent.onShoot(player, stack)
        TACZCameraRecoilHandler.onLocalGunFire(player, stack)
    }

    /** 上游 getCoolDown：不含 5 ms 窗口（服务端校验才留窗口）。 */
    private fun getClientShootCoolDown(stack: ItemStack, iGun: IGun, gunData: GunCombatData): Long {
        val interval = if (iGun.getFireMode(stack) == FireMode.BURST) {
            (gunData.burstMinInterval * 1000f).toLong()
        } else {
            // 与服务端 LivingEntityShoot 用同一套射速（开火模式调整、配件、过热）
            GunPropertyCache.shootIntervalMs(stack, iGun, iGun.getGunId(stack), gunData)
        }
        return coolDownMs(interval, clientShootTimestampMs, GunTime.nowMillis())
    }

    /** 距离下一发还要等待的时间；从未开火（lastShotMs < 0）时为 0。 */
    internal fun coolDownMs(intervalMs: Long, lastShotMs: Long, nowMs: Long): Long {
        if (lastShotMs < 0L) return 0L
        return (intervalMs - (nowMs - lastShotMs)).coerceAtLeast(0L)
    }

    private const val BUTTON_CLICK_GUARD_MS: Long = 50L

    /** 客户端射击冷却（上游 IClientPlayerGunOperator.getClientShootCoolDown），手里不是枪时为 -1 */
    @JvmStatic
    fun getClientShootCoolDownMs(player: EntityPlayerSP): Long {
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: return -1L
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(stack)) ?: return -1L
        return getClientShootCoolDown(stack, iGun, gunData)
    }

    /** 冷却剩余不足这个值时接受射击请求并预约开火（上游固定为 1 tick）。 */
    internal const val SCHEDULE_WINDOW_MS: Long = 50L

    internal data class ShotPlan(val periodMs: Long, val count: Int)

    /** 一次射击请求要播放的发数与间隔：非点射 1 发；点射为点射发数，但不超过余弹数。 */
    internal fun planShots(burst: Boolean, burstCount: Int, burstIntervalMs: Long, ammoCount: Int): ShotPlan {
        val period = if (burst) burstIntervalMs.coerceAtLeast(1L) else 1L
        val count = minOf(ammoCount, if (burst) burstCount.coerceAtLeast(1) else 1)
        return ShotPlan(period, count)
    }

    private fun logFocusedSmokeShootTrigger(
        gunId: String,
        display: GunDisplayInstance?,
        animationTriggered: Boolean,
        phase: String,
    ) {
        if (!FocusedSmokeRuntime.enabled) {
            return
        }
        val stateMachine = display?.animationStateMachine
        com.tacz.legacy.TACZLegacy.logger.info(
            "[FocusedSmoke] SHOOT_ANIMATION_TRIGGER gun={} phase={} triggered={} displayPresent={} smInitialized={}",
            gunId,
            phase,
            animationTriggered,
            display != null,
            stateMachine?.isInitialized ?: false,
        )
    }
}