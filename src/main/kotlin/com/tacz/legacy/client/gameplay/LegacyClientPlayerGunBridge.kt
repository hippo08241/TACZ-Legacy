package com.tacz.legacy.client.gameplay

import com.tacz.legacy.addon.durability.GunDurability
import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.addon.tweaks.client.TweaksClient
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.addon.durability.DurabilityClient
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.entity.ShootResult
import com.tacz.legacy.api.client.other.KeepingItemRenderer
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.client.animation.statemachine.GunAnimationConstant
import com.tacz.legacy.client.gui.GunRefitScreen
import com.tacz.legacy.client.input.ControllerGunInput
import com.tacz.legacy.client.input.ControllerGunInput.Button
import com.tacz.legacy.client.input.LegacyInputExtraCheck
import com.tacz.legacy.client.input.LegacyKeyBindings
import com.tacz.legacy.client.sound.TACZClientGunSoundCoordinator
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerAim
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerBolt
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerCancelReload
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerDraw
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerFireSelect
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerMelee
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerReload
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerZoom
import com.tacz.legacy.integration.aquaacrobatics.AquaAcrobaticsCompat
import com.tacz.legacy.integration.controllable.ControllableCompat
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerCrawl
import com.tacz.legacy.common.entity.shooter.LivingEntityUnload
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerUnloadGun
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.BoltType
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import com.tacz.legacy.common.config.InteractKeyConfigRead
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.entity.EntityList
import net.minecraft.item.ItemStack
import net.minecraft.network.play.client.CPacketEntityAction
import net.minecraft.util.EnumActionResult
import net.minecraft.util.EnumHand
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.text.TextComponentTranslation

internal object LegacyClientPlayerGunBridge {
    private var lastHeldGunSignature: String? = null
    private var lastHeldGunStack: ItemStack? = null
    private var lastShootSuccess: Boolean = false
    private var lastShootKeyDown: Boolean = false

    internal fun onClientTick(): Unit {
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: run {
            resetTransientState()
            return
        }
        val world = mc.world ?: run {
            resetTransientState()
            return
        }
        val operator = IGunOperator.fromLivingEntity(player)

        ControllableCompat.tick()
        syncHeldGun(player, operator)
        processRefitInput(mc, player)
        processOpenConfigInput(mc, player)

        val inGame = LegacyInputExtraCheck.isInGame() && !player.isSpectator
        if (!inGame) {
            ControllerGunInput.clear()
            lastShootSuccess = false
            lastShootKeyDown = false
            if (operator.getSynIsAiming()) {
                setAimState(operator, false)
            }
            if (mc.isGamePaused) {
                operator.tick()
            } else {
                tickWithoutInput(player, operator)
            }
            return
        }

        stopSprintWhileReloading(player, operator)
        processAimInput(player, operator)
        processUnloadInput(player, operator)
        processCrawlInput(player, operator)
        processReloadInput(player, operator)
        processFireSelectInput(player, operator)
        processInspectInput(player, operator)
        processMeleeInput(player)
        processZoomInput(player, operator)
        processInteractInput(mc, player)
        processShootInput(player, operator)
        tickWithoutInput(player, operator)
    }

    /**
     * 与按键无关的处理，打开背包、聊天、改装等界面时也照常进行：
     * 自动换弹（上游 ReloadKey#autoReload）、自动拉栓（LocalPlayerMixin#onTickClientSide）、持枪循环动画（TickAnimationEvent）。
     */
    private fun tickWithoutInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        if (!player.isSpectator) {
            processAutoReload(player, operator)
        }
        tickClientAutoBolt(player, operator)
        operator.tick()
        TweaksClient.tick(player)
        LegacyClientGunAnimationDriver.tickLoopAnimation(player)
    }

    private fun heldGunSignature(player: EntityPlayerSP, stack: ItemStack, iGun: IGun): String =
        "${player.inventory.currentItem}|${iGun.getGunId(stack)}"

    /**
     * 手里的枪还没有经过本地切枪处理（切换快捷栏后，切枪要到下一次客户端 tick 才处理）。
     * 此时服务端已经开始切枪，开火请求会被以 IS_DRAWING 拒绝，因此客户端先拒绝。
     */
    internal fun isDrawPending(player: EntityPlayerSP): Boolean {
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: return false
        return heldGunSignature(player, stack, iGun) != lastHeldGunSignature
    }

    /** 按 F 交换主副手后总要重新切枪：两把同型号的枪互换时 [heldGunSignature] 不变（上游 InventoryEvent#onPlayerSwapMainHand） */
    internal fun onSwapOffHand(): Unit {
        val player = Minecraft.getMinecraft().player ?: return
        if (IGun.mainHandHoldGun(player)) {
            lastHeldGunSignature = null
        }
    }

    private fun syncHeldGun(player: EntityPlayerSP, operator: IGunOperator): Unit {
        if (!IGun.mainHandHoldGun(player)) {
            if (lastHeldGunSignature != null) {
                lastHeldGunStack?.let(::beginPutAwayAndKeep)
                operator.holster()
                LegacyClientShootCoordinator.resetTiming()
                LegacyClientShootCoordinator.resetCharge()
                lastHeldGunSignature = null
                lastHeldGunStack = null
            }
            return
        }
        val mainHand = player.heldItemMainhand
        val iGun = mainHand.item as? IGun ?: return
        val signature = heldGunSignature(player, mainHand, iGun)
        val holder = operator.getDataHolder()
        if (signature != lastHeldGunSignature || holder.currentGunItem == null) {
            lastHeldGunStack?.let(::beginPutAwayAndKeep)
            operator.draw { player.heldItemMainhand }
            TACZNetworkHandler.sendToServer(ClientMessagePlayerDraw())
            LegacyClientGunAnimationDriver.triggerIfInitialized(mainHand, GunAnimationConstant.INPUT_DRAW)
            val display = LegacyClientGunAnimationDriver.resolveDisplayInstance(mainHand)
            TACZClientGunSoundCoordinator.playDrawSound(player, display)
            LegacyClientShootCoordinator.resetTiming()
            LegacyClientShootCoordinator.resetCharge()
            lastHeldGunSignature = signature
            autoReloadSuppressed = false
            boltBeforeReload = false
            queuedReloadTicks = 0
        }
        lastHeldGunStack = mainHand.copy()
    }

    /**
     * 换弹期间不能疾跑：疾跑中开始换弹时立即停止疾跑（之后的 setSprinting(true) 由 LivingEntityMixin 拦截）。
     * 原实现是“疾跑 3 tick 就取消换弹”，乱按移动/疾跑键时换弹会被反复打断、永远装不上子弹。
     */
    private fun stopSprintWhileReloading(player: EntityPlayerSP, operator: IGunOperator): Unit {
        if (!player.isSprinting || !operator.getSynReloadState().stateType.isReloading() || Tweaks.gun { sprintWhileReloading }) {
            return
        }
        player.isSprinting = false
        Minecraft.getMinecraft().connection?.sendPacket(
            CPacketEntityAction(player, CPacketEntityAction.Action.STOP_SPRINTING),
        )
    }

    private fun processAimInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        // 每 tick 都取走按下次数：没拿枪、收枪途中或按住模式下的点击不能留到之后再切换瞄准
        var presses = 0
        while (ControllerGunInput.consumePress(LegacyKeyBindings.AIM, Button.AIM)) {
            presses++
        }
        if (!IGun.mainHandHoldGun(player)) {
            if (operator.getSynIsAiming()) {
                setAimState(operator, false)
            }
            return
        }
        // 上游 LocalPlayerAim.tickAimingProgress：还在收上一把枪时不能瞄准
        if (GunTime.nowMillis() < operator.getDataHolder().drawTimestamp) {
            if (operator.getSynIsAiming()) {
                setAimState(operator, false)
            }
            return
        }
        if (LegacyConfigManager.client.holdToAim) {
            val shouldAim = ControllerGunInput.isDown(LegacyKeyBindings.AIM, Button.AIM)
            if (operator.getSynIsAiming() != shouldAim) {
                setAimState(operator, shouldAim)
            }
            return
        }
        if (presses % 2 != 0) {
            setAimState(operator, !operator.getSynIsAiming())
        }
    }

    /**
     * 趴下键（与上游 CrawlKey 一致）：HoldToCrawl 为 true 时按住趴下、松开站起，否则按一下切换。
     * 是否真的能趴下由服务端判断（Aqua Acrobatics 未安装、骑乘、飞行、手持的枪不允许趴下等）。
     */
    private fun processCrawlInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        var presses = 0
        while (ControllerGunInput.consumePress(LegacyKeyBindings.CRAWL, Button.CRAWL)) {
            presses++
        }
        if (Tweaks.isOn { !crawl.enabled }) {
            return
        }
        val crawling = operator.getDataHolder().isCrawling
        val wanted: Boolean
        if (LegacyConfigManager.client.holdToCrawl) {
            wanted = ControllerGunInput.isDown(LegacyKeyBindings.CRAWL, Button.CRAWL)
            if (wanted == crawling) {
                lastCrawlRequest = wanted
                return
            }
            // 服务端可能暂时不允许（如在空中），按住期间每 10 tick 重试一次
            if (wanted == lastCrawlRequest && player.ticksExisted - lastCrawlRequestTick < CRAWL_RETRY_TICKS) {
                return
            }
        } else {
            if (presses % 2 == 0) {
                return
            }
            wanted = !crawling
        }
        lastCrawlRequest = wanted
        lastCrawlRequestTick = player.ticksExisted
        if (wanted && !AquaAcrobaticsCompat.isLoaded) {
            if (presses > 0) {
                player.sendStatusMessage(TextComponentTranslation("message.tacz.crawl.require_aqua_acrobatics"), true)
            }
            return
        }
        TACZNetworkHandler.sendToServer(ClientMessagePlayerCrawl(wanted))
    }

    private var lastCrawlRequest: Boolean = false
    private var lastCrawlRequestTick: Int = 0
    private const val CRAWL_RETRY_TICKS: Int = 10

    /** 卸弹后暂停自动换弹（否则弹匣一空就会立刻自动换弹），手动换弹或切枪时恢复 */
    private var autoReloadSuppressed: Boolean = false

    /** 卸弹（与上游 LocalPlayerUnload 一致）：先在本地判断能否卸弹并给出提示，再请求服务端执行 */
    private fun processUnloadInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        while (LegacyKeyBindings.UNLOAD.isPressed) {
            requestUnload(player, operator)
        }
    }

    /** @return 是否向服务端发出了卸弹请求 */
    internal fun requestUnload(player: EntityPlayerSP, operator: IGunOperator): Boolean {
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: return false
        val busy = LegacyClientShootCoordinator.isShotPending() || LegacyClientShootCoordinator.hasPendingShoot() ||
            LegacyClientShootCoordinator.isCharging ||
            operator.getSynReloadState().stateType.isReloading() || operator.getSynIsBolting() ||
            operator.getSynShootCoolDown() != 0L || operator.getSynDrawCoolDown() != 0L ||
            operator.getSynMeleeCoolDown() != 0L || operator.getSynSprintTime() > 0f ||
            operator.getSynIsAiming() || operator.getSynAimingProgress() > 0f || player.isSprinting
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(stack))
        if (busy || gunData == null || Tweaks.gun { !allowUnload }) {
            player.sendStatusMessage(TextComponentTranslation("message.tacz.unload.cannot"), true)
            return false
        }
        if (!LivingEntityUnload.canUnloadAmmo(iGun, stack, gunData)) {
            player.sendStatusMessage(TextComponentTranslation("message.tacz.unload.unsupported"), true)
            return false
        }
        if (LivingEntityUnload.loadedAmmoCount(iGun, stack, gunData) <= 0) {
            player.sendStatusMessage(TextComponentTranslation("message.tacz.unload.no_ammo"), true)
            return false
        }
        autoReloadSuppressed = true
        LegacyClientShootCoordinator.resetCharge()
        TACZClientGunSoundCoordinator.stopPlayGunSound()
        TACZNetworkHandler.sendToServer(ClientMessagePlayerUnloadGun(player.inventory.currentItem, iGun.getGunId(stack)))
        return true
    }

    /** 附加内容允许射击中换弹时，按键那一刻正好有一发还没打出去，就在接下来几 tick 里再试 */
    private var queuedReloadTicks: Int = 0

    private const val RELOAD_QUEUE_TICKS: Int = 5

    /** 附加内容关闭了自动拉栓：要先拉栓才能换弹，拉完后继续换弹（上游 LocalPlayerBoltMixin / LocalPlayerReloadMixin） */
    private var boltBeforeReload: Boolean = false

    private fun processReloadInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        val whileShooting = Tweaks.gun { reloadWhileShooting }
        while (ControllerGunInput.consumePress(LegacyKeyBindings.RELOAD, Button.RELOAD)) {
            autoReloadSuppressed = false
            queuedReloadTicks = if (whileShooting) RELOAD_QUEUE_TICKS else 1
        }
        if (queuedReloadTicks <= 0) {
            return
        }
        queuedReloadTicks--
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: return
        if (iGun.useInventoryAmmo(stack)) {
            return
        }
        if (Tweaks.gun { manualBolting } && needsBolt(player, operator, stack, iGun)) {
            boltBeforeReload = true
            queuedReloadTicks = 0
            return
        }
        if (requestReload(player, operator, stack, iGun)) {
            queuedReloadTicks = 0
        }
    }

    /**
     * 本地发起换弹；状态确实发生变化时才通知服务端并播放动画与音效。
     * @return 是否开始了换弹
     */
    private fun requestReload(player: EntityPlayerSP, operator: IGunOperator, stack: ItemStack, iGun: IGun): Boolean {
        // 射击/切枪/拉栓由 operator.reload() 自己判断；近战冷却只在客户端状态锁里
        // 蓄力期间不接受换弹，避免重置蓄力或覆盖蓄力动画
        if (operator.getSynMeleeCoolDown() > 0L || LegacyClientShootCoordinator.isShotPending() || LegacyClientShootCoordinator.isCharging) {
            return false
        }
        // 上游：开火后 100 ms 内不接受换弹。附加内容允许射击中换弹时不看：连发枪的射击间隔比它还短
        if (LegacyClientShootCoordinator.isWithinLastShot(RELOAD_AFTER_SHOOT_GUARD_MS) && !Tweaks.gun { reloadWhileShooting }) {
            return false
        }
        val noAmmo = isEmptyForSound(player, stack, iGun, countInventory = false)
        val before = operator.getSynReloadState().stateType
        operator.reload()
        if (before == operator.getSynReloadState().stateType) {
            return false
        }
        LegacyClientShootCoordinator.resetCharge()
        TACZNetworkHandler.sendToServer(ClientMessagePlayerReload())
        LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_RELOAD)
        val display = LegacyClientGunAnimationDriver.resolveDisplayInstance(stack)
        TACZClientGunSoundCoordinator.stopPlayGunSound()
        TACZClientGunSoundCoordinator.playReloadSound(player, display, noAmmo)
        return true
    }

    private const val RELOAD_AFTER_SHOOT_GUARD_MS: Long = 100L

    /**
     * 换弹/检视音效选“空仓”版本的条件（上游 LocalPlayerReload.doReload / LocalPlayerInspect）：
     * 开膛待击的枪看弹匣（检视时背包直读的枪看背包），其余看膛内有没有子弹。
     */
    private fun isEmptyForSound(player: EntityPlayerSP, stack: ItemStack, iGun: IGun, countInventory: Boolean): Boolean {
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(stack)) ?: return iGun.getCurrentAmmoCount(stack) <= 0
        if (gunData.boltType != BoltType.OPEN_BOLT) {
            return !iGun.hasBulletInBarrel(stack)
        }
        if (countInventory && iGun.useInventoryAmmo(stack)) {
            return LegacyRuntimeTooltipSupport.countInventoryAmmo(player, stack) <= 0
        }
        return iGun.getCurrentAmmoCount(stack) <= 0
    }

    /**
     * 请求打断换弹（上游 LocalPlayerReload.cancelReload）：通知服务端，在本地预测状态上调用同一个
     * interrupt_reload，并向状态机输入 cancel_reload。是否真的停下由枪械脚本决定；
     * 没有 interrupt_reload 的弹匣枪会继续换弹，默认状态机也不处理该输入。
     */
    internal fun interruptReload(player: EntityPlayerSP) {
        val stack = player.heldItemMainhand
        if (stack.item !is IGun) {
            return
        }
        val operator = IGunOperator.fromLivingEntity(player)
        if (!operator.getSynReloadState().stateType.isReloading()) {
            return
        }
        if (LegacyClientGunAnimationDriver.resolveDisplayInstance(stack) == null) {
            return
        }
        TACZNetworkHandler.sendToServer(ClientMessagePlayerCancelReload())
        operator.cancelReload()
        LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_CANCEL_RELOAD)
    }

    /** 本地发起拉栓；真正进入拉栓状态时才通知服务端并播放动画与音效。 */
    private fun requestBolt(player: EntityPlayerSP, operator: IGunOperator, stack: ItemStack): Unit {
        if (operator.getSynIsBolting()) {
            return
        }
        operator.bolt()
        if (!operator.getSynIsBolting()) {
            return
        }
        TACZNetworkHandler.sendToServer(ClientMessagePlayerBolt())
        LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_BOLT)
        val display = LegacyClientGunAnimationDriver.resolveDisplayInstance(stack)
        TACZClientGunSoundCoordinator.playBoltSound(player, display)
    }

    /**
     * 上游 LocalPlayerDataHolder 的客户端状态锁：换弹中、射击/切枪/近战冷却中、拉栓中，
     * 以及已经预约但还没开火的射击期间，不能切换射击模式、检视、近战或拉栓。
     */
    private fun isStateLocked(operator: IGunOperator, ignoreShooting: Boolean = false): Boolean {
        val shooting = LegacyClientShootCoordinator.isShotPending() || operator.getSynShootCoolDown() > 0L
        return shooting && !ignoreShooting || LegacyClientShootCoordinator.isCharging ||
            operator.getSynReloadState().stateType.isReloading() ||
            operator.getSynDrawCoolDown() > 0L ||
            operator.getSynIsBolting() ||
            operator.getSynMeleeCoolDown() > 0L
    }

    private fun processFireSelectInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        while (ControllerGunInput.consumePress(LegacyKeyBindings.FIRE_SELECT, Button.FIRE_SELECT)) {
            val stack = player.heldItemMainhand
            val iGun = stack.item as? IGun ?: continue
            if (isStateLocked(operator, ignoreShooting = Tweaks.gun { fireSelectWhileShooting })) {
                continue
            }
            val before = iGun.getFireMode(stack)
            operator.fireSelect()
            if (before != iGun.getFireMode(stack)) {
                TACZClientGunSoundCoordinator.playFireSelectSound(player, LegacyClientGunAnimationDriver.resolveDisplayInstance(stack))
                TACZNetworkHandler.sendToServer(ClientMessagePlayerFireSelect())
                LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_FIRE_SELECT)
            }
        }
    }

    private fun processInspectInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        while (ControllerGunInput.consumePress(LegacyKeyBindings.INSPECT, Button.INSPECT)) {
            val stack = player.heldItemMainhand
            if (stack.item !is IGun) {
                continue
            }
            if (isStateLocked(operator)) {
                continue
            }
            if (cancelInspection(player, stack)) {
                continue
            }
            val iGun = stack.item as IGun
            // 上游 LocalPlayerInspect：停止正在播放的枪械音效，按空仓与否播放检视音效
            val noAmmo = isEmptyForSound(player, stack, iGun, countInventory = true)
            TACZClientGunSoundCoordinator.stopPlayGunSound()
            TACZClientGunSoundCoordinator.playInspectSound(player, LegacyClientGunAnimationDriver.resolveDisplayInstance(stack), noAmmo)
            LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_INSPECT)
            DurabilityClient.onInspect(player, stack)
        }
    }

    private var lastInspectTime: Long = 0L

    private const val CANCEL_INSPECT_TICKS: Long = 3L * 20L

    /** 附加内容：3 秒内再按一次检视键就停止检视（上游 LocalPlayerInspectMixin）。卡弹时检视是用来排除故障的，不停止 */
    private fun cancelInspection(player: EntityPlayerSP, stack: ItemStack): Boolean {
        if (!Tweaks.gun { cancelInspection } || GunDurability.blocked(stack) != null) {
            return false
        }
        val now = player.world.totalWorldTime
        if (now - lastInspectTime !in 0..CANCEL_INSPECT_TICKS) {
            lastInspectTime = now
            return false
        }
        lastInspectTime = 0L
        TACZClientGunSoundCoordinator.stopPlayGunSound()
        LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_INSPECT_RETREAT)
        return true
    }

    private fun processOpenConfigInput(mc: Minecraft, player: EntityPlayerSP) {
        while (LegacyKeyBindings.OPEN_CONFIG.isPressed) {
            if (mc.currentScreen != null || !LegacyInputExtraCheck.isInGame() || player.isSpectator) {
                continue
            }
            mc.displayGuiScreen(com.tacz.legacy.client.gui.config.LegacyConfigScreen(null))
        }
    }

    private fun processRefitInput(mc: Minecraft, player: EntityPlayerSP) {
        while (LegacyKeyBindings.REFIT.isPressed) {
            when (mc.currentScreen) {
                is GunRefitScreen -> {
                    mc.displayGuiScreen(null)
                    continue
                }
                null -> Unit
                else -> continue
            }
            if (!LegacyInputExtraCheck.isInGame() || player.isSpectator) {
                continue
            }
            if (!IGun.mainHandHoldGun(player)) {
                continue
            }
            val gunStack = player.heldItemMainhand
            if (!LegacyGunRefitRuntime.canOpenRefit(gunStack) || !Tweaks.canRefit(player)) {
                continue
            }
            mc.displayGuiScreen(GunRefitScreen())
        }
    }

    private var lastZoomKeyDown: Boolean = false

    /**
     * 瞄准时按下倍率键切换瞄具倍率（与上游 ZoomKey 一致）。
     * 默认与近战共用 V 键：Forge 1.12 中同键的两个绑定只有一个能收到 isPressed，
     * 因此倍率键用按下沿检测（isKeyDown 对共用按键的所有绑定都有效）。
     */
    private fun processZoomInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        while (LegacyKeyBindings.ZOOM.isPressed) {
            // 只用按下沿判断，这里只清空按键计数
        }
        val down = LegacyKeyBindings.ZOOM.isKeyDown
        val pressed = (down && !lastZoomKeyDown) || ControllerGunInput.consumePress(Button.ZOOM)
        lastZoomKeyDown = down
        if (!pressed || !IGun.mainHandHoldGun(player) || !operator.getSynIsAiming()) {
            return
        }
        TACZNetworkHandler.sendToServer(ClientMessagePlayerZoom())
    }

    private fun processMeleeInput(player: EntityPlayerSP): Unit {
        while (ControllerGunInput.consumePress(LegacyKeyBindings.MELEE, Button.MELEE)) {
            val stack = player.heldItemMainhand
            val operator = IGunOperator.fromLivingEntity(player)
            // 与上游一致：瞄准时不近战（默认同为 V 键的倍率切换优先）
            if (operator.getSynIsAiming()) {
                continue
            }
            if (isStateLocked(operator)) {
                continue
            }
            val meleeInput = LegacyClientGunAnimationDriver.determineMeleeInput(stack) ?: continue
            // 本地判定（切枪/拉栓/冷却/事件）并记录冷却时间；服务端不会把冷却同步回来
            val before = operator.getDataHolder().meleeTimestamp
            operator.melee()
            if (operator.getDataHolder().meleeTimestamp == before) {
                continue
            }
            val display = LegacyClientGunAnimationDriver.resolveDisplayInstance(stack)
            TACZClientGunSoundCoordinator.playMeleeSound(player, display, meleeInput)
            TACZNetworkHandler.sendToServer(ClientMessagePlayerMelee())
            LegacyClientGunAnimationDriver.triggerIfInitialized(stack, meleeInput)
        }
    }

    private fun processInteractInput(mc: Minecraft, player: EntityPlayerSP): Unit {
        while (ControllerGunInput.consumePress(LegacyKeyBindings.INTERACT, Button.INTERACT)) {
            if (!IGun.mainHandHoldGun(player)) {
                continue
            }
            val hit = mc.objectMouseOver ?: continue
            when (hit.typeOfHit) {
                RayTraceResult.Type.BLOCK -> {
                    val pos = hit.blockPos ?: continue
                    val state = player.world.getBlockState(pos)
                    // 弹药储存箱：取出一组当前枪械的弹药（与上游 InteractKey 一致）
                    if (state.block is com.tacz.legacy.common.block.LegacyAmmoStorageBlock) {
                        com.tacz.legacy.common.network.TACZNetworkHandler.sendToServer(
                            com.tacz.legacy.common.network.message.client.ClientMessageAmmoStorageInteract(pos),
                        )
                        continue
                    }
                    if (state.block is com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock) {
                        com.tacz.legacy.client.event.DisplayCaseLockHint.showForTarget(mc, lockedOnly = true)
                    }
                    if (!InteractKeyConfigRead.canInteractBlock(state.block)) {
                        continue
                    }
                    val world = mc.world ?: continue
                    val result = mc.playerController.processRightClickBlock(player, world, pos, hit.sideHit, hit.hitVec, EnumHand.MAIN_HAND)
                    if (result == EnumActionResult.PASS) {
                        mc.playerController.processRightClick(player, world, EnumHand.MAIN_HAND)
                    }
                }
                RayTraceResult.Type.ENTITY -> {
                    val entity = hit.entityHit ?: continue
                    if (EntityList.getKey(entity)?.let(InteractKeyConfigRead::canInteractEntity) != true) {
                        continue
                    }
                    val result = mc.playerController.interactWithEntity(player, entity, hit, EnumHand.MAIN_HAND)
                    if (result == EnumActionResult.PASS) {
                        mc.playerController.processRightClick(player, player.world, EnumHand.MAIN_HAND)
                    }
                }
                else -> Unit
            }
        }
    }

    /**
     * 客户端自动拉拴 tick。与上游 LocalPlayerBolt.tickAutoBolt() 行为一致：
     * 每 tick 检查是否需要拉拴，自动触发拉拴操作，并在膛内弹药同步到位后结束拉拴状态。
     */
    private fun tickClientAutoBolt(player: EntityPlayerSP, operator: IGunOperator) {
        val data = operator.getDataHolder()
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: run {
            data.isBolting = false
            return
        }

        // 尝试触发拉拴（与上游 bolt() 条件对齐）
        if (!data.isBolting) {
            if (boltBeforeReload && !isStateLocked(operator) && !needsBolt(player, operator, stack, iGun)) {
                boltBeforeReload = false
                requestReload(player, operator, stack, iGun)
                return
            }
            if (!needsBolt(player, operator, stack, iGun)) return
            // 附加内容可以关闭自动拉栓，改为点击开火键（见 processShootInput）
            if (!boltBeforeReload && Tweaks.gun { manualBolting }) return
            // 上游客户端在射击冷却结束前保持状态锁，拉栓要等冷却结束后才开始
            if (isStateLocked(operator)) return

            requestBolt(player, operator, stack)
        }

        // 对于客户端来说，膛内弹药被填入的状态同步到客户端的瞬间，bolt 过程才算完全结束
        if (data.isBolting && iGun.hasBulletInBarrel(stack)) {
            data.isBolting = false
        }
    }

    /** 手动拉栓的枪膛内没有子弹，而弹匣（或背包）里还有 */
    private fun needsBolt(player: EntityPlayerSP, operator: IGunOperator, stack: ItemStack, iGun: IGun): Boolean {
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(stack)) ?: return false
        if (gunData.boltType != BoltType.MANUAL_ACTION || iGun.hasBulletInBarrel(stack)) {
            return false
        }
        return if (iGun.useInventoryAmmo(stack)) {
            iGun.hasInventoryAmmo(player, stack, operator.needCheckAmmo())
        } else {
            iGun.getCurrentAmmoCount(stack) >= 1
        }
    }

    /**
     * 开火键（上游 ShootKey.autoShoot + LocalPlayerMixin#chargeShoot / #shoot）：每 tick 先推进蓄力，
     * 蓄力允许时再尝试开火。没有蓄力配置的开火模式按住即开火。
     */
    private fun processShootInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: run {
            lastShootSuccess = false
            lastShootKeyDown = false
            LegacyClientShootCoordinator.resetCharge()
            return
        }
        val shootDown = ControllerGunInput.isDown(LegacyKeyBindings.SHOOT, Button.SHOOT)
        val gunId = iGun.getGunId(stack)
        val fireMode = iGun.getFireMode(stack)
        val isBurstAuto = fireMode == FireMode.BURST && LegacyRuntimeTooltipSupport.isContinuousBurst(gunId)
        val canContinuouslyShoot = fireMode == FireMode.AUTO || isBurstAuto
        val shouldCharge = shootDown && (canContinuouslyShoot || !lastShootSuccess)

        if (shootDown) {
            stopSprint(player)
        }
        if (shouldCharge) {
            autoReloadSuppressed = false
        }
        val canShoot = LegacyClientShootCoordinator.chargeShoot(player, operator, shouldCharge)
        if (shouldCharge && !canShoot) {
            // 蓄力拒绝开火时仍响应打断换弹；允许开火时由下面的开火处理
            interruptReload(player)
        }
        if (canShoot) {
            stopSprint(player)
            if (!canContinuouslyShoot && lastShootSuccess) {
                // 非连发：按住上一发的扳机时不能继续开火（上游在这里直接返回）
                lastShootKeyDown = shootDown
                return
            }
            // 上游 LocalPlayerMixin#shoot：尝试开火会解除卸弹后的自动换弹暂停，并先请求打断换弹
            autoReloadSuppressed = false
            interruptReload(player)
            val result = attemptShoot(player, operator)
            if (result == ShootResult.SUCCESS) {
                lastShootSuccess = true
                ControllableCompat.onGunShoot(stack, fireMode)
            } else if (result == ShootResult.NEED_BOLT) {
                requestBolt(player, operator, stack)
            } else if (result == ShootResult.UNKNOWN_FAIL && !lastShootKeyDown && fireMode == FireMode.UNKNOWN) {
                player.sendMessage(TextComponentTranslation("message.tacz.fire_select.fail"))
            }
        }
        if (!shootDown) {
            lastShootSuccess = false
            TACZClientGunSoundCoordinator.resetDryFireSound()
        }
        lastShootKeyDown = shootDown
    }

    /** 开火、蓄力时停止疾跑（上游 LocalPlayerSprint.stopSprint），先停再判断能否开火 */
    private fun stopSprint(player: EntityPlayerSP) {
        if (!player.isSprinting || Tweaks.gun { shootWhileSprinting }) {
            return
        }
        player.setSprinting(false)
        Minecraft.getMinecraft().connection?.sendPacket(
            CPacketEntityAction(player, CPacketEntityAction.Action.STOP_SPRINTING),
        )
    }

    private fun beginPutAwayAndKeep(stack: ItemStack) {
        val putAwayTimeMs = LegacyClientGunAnimationDriver.resolvePutAwayTimeMs(stack)
        val started = LegacyClientGunAnimationDriver.beginPutAway(stack)
        if (started && putAwayTimeMs > 0L) {
            val display = LegacyClientGunAnimationDriver.resolveDisplayInstance(stack)
            TACZClientGunSoundCoordinator.playPutAwaySound(Minecraft.getMinecraft().player, display)
            KeepingItemRenderer.getRenderer()?.keep(stack.copy(), putAwayTimeMs)
        }
    }

    private fun processAutoReload(player: EntityPlayerSP, operator: IGunOperator): Unit {
        if (!LegacyConfigManager.client.autoReload || autoReloadSuppressed || player.ticksExisted % 5 != 0) {
            return
        }
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: return
        if (iGun.useInventoryAmmo(stack)) {
            return
        }
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(stack)) ?: return
        val ammoCount = LegacyRuntimeTooltipSupport.getCurrentAmmoWithBarrel(stack, iGun, gunData)
        if (ammoCount > 0) {
            return
        }
        // 与手动换弹走同一路径（原实现自动换弹时不播放换弹音效）
        requestReload(player, operator, stack, iGun)
    }

    private fun attemptShoot(player: EntityPlayerSP, operator: IGunOperator): ShootResult {
        return LegacyClientShootCoordinator.attemptShoot(player, operator)
    }

    fun setAimState(operator: IGunOperator, aiming: Boolean): Unit {
        if (operator.getSynIsAiming() == aiming) {
            return
        }
        operator.aim(aiming)
        // 换弹/拉栓中被 force_aim_exit 拦下时不发包（按住瞄准键时否则每 tick 都会发一次）
        if (operator.getSynIsAiming() != aiming) {
            return
        }
        TACZNetworkHandler.sendToServer(ClientMessagePlayerAim(aiming))
    }

    private fun resetTransientState(): Unit {
        lastHeldGunSignature = null
        lastHeldGunStack = null
        lastShootSuccess = false
        lastShootKeyDown = false
        ControllerGunInput.clear()
        LegacyClientShootCoordinator.resetTiming()
        LegacyClientShootCoordinator.resetCharge()
        LegacyClientGunAnimationDriver.clearTransientState()
    }
}
