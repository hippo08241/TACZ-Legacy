package com.tacz.legacy.harness.client

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.harness.client.compat.CompatSuite
import net.minecraft.client.settings.KeyBinding
import net.minecraft.network.play.client.CPacketEntityAction
import com.tacz.legacy.common.entity.shooter.GunScriptHooks
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.client.animation.AnimationController
import com.tacz.legacy.api.client.animation.ObjectAnimationRunner
import com.tacz.legacy.api.client.animation.statemachine.AnimationStateMachine
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.entity.ShootResult
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.client.animation.statemachine.GunAnimationConstant
import com.tacz.legacy.client.gui.GunRefitScreen
import com.tacz.legacy.client.gameplay.LegacyClientGunAnimationDriver
import com.tacz.legacy.client.gameplay.LegacyClientShootCoordinator
import com.tacz.legacy.client.gameplay.LegacyClientPlayerGunBridge
import com.tacz.legacy.client.model.BedrockGunModel
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.mixin.minecraft.client.MinecraftInvoker
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.harness.CaptureOverrides
import com.tacz.legacy.harness.FocusedSmokePlanner
import com.tacz.legacy.harness.FocusedSmokeRuntime
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerAim
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerReload
import com.tacz.legacy.common.network.message.event.ServerMessageSound
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.client.gui.GuiChat
import net.minecraft.client.gui.GuiMainMenu
import net.minecraft.init.Blocks
import net.minecraft.network.INetHandler
import net.minecraft.network.play.client.CPacketHeldItemChange
import net.minecraft.util.EnumFacing
import net.minecraft.util.EnumHand
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.math.Vec3d
import net.minecraft.world.GameType
import net.minecraft.world.WorldSettings
import net.minecraft.world.WorldType
import net.minecraftforge.client.event.RenderSpecificHandEvent
import net.minecraftforge.event.world.WorldEvent
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext
import net.minecraftforge.fml.common.gameevent.TickEvent
import net.minecraftforge.fml.relauncher.Side
import org.lwjgl.opengl.Display
import kotlin.math.abs
import kotlin.math.max

internal object FocusedSmokeClientHooks {
    private const val WORLD_LOAD_TIMEOUT_MS: Long = 45_000L
    private const val FOREIGN_MENU_TIMEOUT_MS: Long = 8_000L
    private const val GEAR_TIMEOUT_MS: Long = 20_000L
    private const val BASELINE_DELAY_MS: Long = 2_500L
    private const val ANIMATION_WAIT_MS: Long = 8_000L
    private const val REFIT_PREVIEW_WAIT_MS: Long = 1_600L
    private const val REFIT_TOGGLE_DELAY_MS: Long = 120L
    private const val REFIT_FOCUS_DELAY_MS: Long = 350L
    private const val REFIT_INSTALL_DELAY_MS: Long = 700L
    private const val REFIT_INSTALL_VERIFY_DELAY_MS: Long = 1_050L
    private const val REFIT_LASER_PREVIEW_DELAY_MS: Long = 1_180L
    private const val ADS_READY_WAIT_MS: Long = 8_000L
    private const val ADS_READY_THRESHOLD: Float = 0.95f
    private const val RELOAD_TIMEOUT_PADDING_MS: Long = 3_000L
    private const val RELOAD_TOLERANCE_MS: Long = 250L
    private const val REGULAR_PROJECTILE_WAIT_MS: Long = 8_000L
    private const val GHOST_STRESS_CYCLES: Int = 6
    private const val RELOAD_INTERRUPT_DELAY_MS: Long = 2600L
    private const val PAUSE_TEST_DURATION_MS: Long = 2000L
    private const val SCRIPTED_RELOAD_TIMEOUT_MS: Long = 15_000L
    private const val GHOST_STRESS_CYCLE_TICKS: Int = 25
    private const val EXPLOSION_WAIT_MS: Long = 15_000L
    private const val SHOOT_RETRY_INTERVAL_MS: Long = 750L
    private const val EXPLOSIVE_SHOT_PITCH: Float = 45.0f

    private enum class Step {
        WAIT_MENU,
        WAIT_WORLD,
        WAIT_GEAR,
        WAIT_BASELINE,
        WAIT_FIRST_RENDER,
        ATTEMPT_LEFT_CLICK_SUPPRESSION,
        ATTEMPT_REFIT,
        WAIT_REFIT,
        ATTEMPT_ADS,
        WAIT_ADS,
        ATTEMPT_INSPECT,
        WAIT_INSPECT,
        ATTEMPT_RELOAD,
        WAIT_RELOAD,
        ATTEMPT_REGULAR_SHOT,
        WAIT_REGULAR_PROJECTILE,
        GHOST_SHOT_STRESS,
        RPM_TEST,
        CRAFT_OPEN,
        CRAFT_WAIT,
        SWITCH_EXPLOSIVE,
        ATTEMPT_EXPLOSIVE_SHOT,
        WAIT_EXPLOSION,
        COMPLETE,
        FAILED,
    }

    private var step: Step = Step.WAIT_MENU
    private var stepEnteredAtMs: Long = System.currentTimeMillis()
    private var worldLaunchRequested: Boolean = false
    private var worldReadyAtMs: Long = 0L
    private var animationTimeoutLogged: Boolean = false
    private var lastShootAttemptAtMs: Long = 0L
    private var originalPauseOnLostFocus: Boolean? = null
    private var keepAliveGuiActive: Boolean = false
    private var syntheticServerSoundDispatched: Boolean = false
    private var syntheticServerSoundSkipped: Boolean = false
    private var refitFocusTriggered: Boolean = false
    private var refitPropertiesToggleTriggered: Boolean = false
    private var refitInstallTriggered: Boolean = false
    private var refitInstallVerified: Boolean = false
    private var refitLaserPreviewTriggered: Boolean = false
    private var refitExpectedAttachmentId: String? = null
    private var reloadStartedAtMs: Long = 0L
    private var reloadTimingScripted: Boolean = false
    private var ghostStressTick: Int = -1
    private var craftState: Int = 0
    private var craftGuiOpenedAtMs: Long = 0L
    private var craftResultBefore: Int = 0
    private var craftMaterialBefore: Int = 0
    private var ghostStressClientShots: Int = 0
    private var reloadStartAmmo: Int = 0
    private var reloadStartInventoryAmmo: Int = 0
    private var expectedReloadDurationMs: Long = 0L
    private var reloadGunId: String? = null

    @SubscribeEvent
    fun onClientTickStart(event: TickEvent.ClientTickEvent) {
        // 换弹乱按测试期间：原版每 tick 会因窗口无焦点而清除 inGameHasFocus，在 tick 开始时重新置位
        if (event.phase == TickEvent.Phase.START && savedMovementInput != null) {
            val mc = Minecraft.getMinecraft()
            // 测试世界里可能开着聊天界面，界面打开时输入处理会被跳过
            if (mc.currentScreen != null) {
                mc.currentScreen = null
            }
            mc.inGameHasFocus = true
        }
    }

    @SubscribeEvent
    fun onClientTick(event: TickEvent.ClientTickEvent) {
        if (event.phase != TickEvent.Phase.END || !FocusedSmokeRuntime.enabled) {
            return
        }
        val mc = Minecraft.getMinecraft()
        ensurePauseOnLostFocusDisabled(mc)
        if (FocusedSmokeRuntime.hasFailed()) {
            FocusedSmokeRuntime.setForcedAimActive(false)
            step = Step.FAILED
            restorePauseOnLostFocus(mc)
            return
        }
        if (FocusedSmokeRuntime.hasPassed()) {
            // 截图用：保持开镜，便于拍下完全开镜后的画面（含 FOV 放大）
            if (!java.lang.Boolean.getBoolean("tacz.focusedSmoke.holdAimAfterPass")) {
                FocusedSmokeRuntime.setForcedAimActive(false)
            }
            val passedPlayer = mc.player
            if (java.lang.Boolean.getBoolean("tacz.focusedSmoke.gunShowTest") && passedPlayer != null && passedPlayer.inventory.currentItem != 1) {
                // 截图用：改拿 1 号栏，0 号栏的枪应挂到背上
                switchHotbarSlot(passedPlayer, 1)
                TACZLegacy.logger.info("[FocusedSmoke] GUN_SHOW_READY offhand={} slot0={}", passedPlayer.heldItemOffhand.item, passedPlayer.inventory.getStackInSlot(0).item)
            }
            step = Step.COMPLETE
            GuiStageSmoke.tick(mc)
            if (!CompatSuite.tick()) {
                GuiParityCapture.tick()
            }
            // 截图模式（延长了枪口火焰显示）下不恢复“失焦暂停”，否则 Xvfb 下会立即弹出暂停菜单挡住画面
            if (!CaptureOverrides.holdsFlash) {
                restorePauseOnLostFocus(mc)
            }
            return
        }
        val world = mc.world
        val player = mc.player
        if (world == null || player == null) {
            handleOutOfWorld(mc)
            return
        }

        if (worldReadyAtMs == 0L) {
            worldReadyAtMs = System.currentTimeMillis()
            // 0 = 第一人称；1/2 = 第三人称（背后/正面），用于检查第三人称下的枪口火焰等效果
            mc.gameSettings.thirdPersonView = Integer.getInteger("tacz.focusedSmoke.thirdPersonView", 0).coerceIn(0, 2)
            transition(Step.WAIT_GEAR, "CLIENT_WORLD_READY dimension=${world.provider.dimension} player=${player.name}")
        }

        maintainClientLiveness(mc)

        if (CompatSuite.standalone) {
            if (System.currentTimeMillis() - worldReadyAtMs > 3000L) {
                CompatSuite.tick()
            }
            return
        }

        when (step) {
            Step.WAIT_GEAR -> handleWaitGear(player)
            Step.WAIT_BASELINE -> handleWaitBaseline(player)
            Step.WAIT_FIRST_RENDER -> handleWaitFirstRender(player)
            Step.ATTEMPT_LEFT_CLICK_SUPPRESSION -> handleAttemptLeftClickSuppression(player)
            Step.ATTEMPT_REFIT -> handleAttemptRefit(player)
            Step.WAIT_REFIT -> handleWaitRefit(player)
            Step.ATTEMPT_ADS -> handleAttemptAds(player)
            Step.WAIT_ADS -> handleWaitAds(player)
            Step.ATTEMPT_INSPECT -> handleAttemptInspect(player)
            Step.WAIT_INSPECT -> handleWaitInspect()
            Step.ATTEMPT_RELOAD -> handleAttemptReload(player)
            Step.WAIT_RELOAD -> handleWaitReload(player)
            Step.ATTEMPT_REGULAR_SHOT -> handleAttemptRegularShot(player)
            Step.WAIT_REGULAR_PROJECTILE -> handleWaitRegularProjectile()
            Step.GHOST_SHOT_STRESS -> handleGhostShotStress(player)
            Step.RPM_TEST -> handleRpmTest(player)
            Step.CRAFT_OPEN -> handleCraftOpen(player)
            Step.CRAFT_WAIT -> handleCraftWait(player)
            Step.SWITCH_EXPLOSIVE -> handleSwitchExplosive(player)
            Step.ATTEMPT_EXPLOSIVE_SHOT -> handleAttemptExplosiveShot(player)
            Step.WAIT_EXPLOSION -> handleWaitExplosion()
            Step.COMPLETE,
            Step.FAILED,
            Step.WAIT_MENU,
            Step.WAIT_WORLD -> Unit
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    fun onRenderHand(event: RenderSpecificHandEvent) {
        if (!FocusedSmokeRuntime.enabled || event.hand != EnumHand.MAIN_HAND) {
            return
        }
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: return
        val stack = event.itemStack
        val iGun = stack.item as? IGun ?: return
        val gunId = iGun.getGunId(stack)
        val plan = FocusedSmokeRuntime.currentPlan() ?: return
        if (gunId != plan.regularGunId && gunId != plan.explosiveGunId) {
            return
        }
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val displaySummary = FocusedSmokePlanner.describeGunDisplay(snapshot, gunId)
        val displayId = TACZGunPackPresentation.resolveGunDisplayId(snapshot, gunId)
        val displayInstance = LegacyClientGunAnimationDriver.resolveDisplayInstance(stack)
        val gunModel = displayInstance?.gunModel
        val stateMachine = displayInstance?.animationStateMachine
        val stateNames = reflectStateNames(stateMachine)
        val runnerSummary = reflectRunnerSummary(stateMachine?.animationController)
        val attachmentSummary = collectAttachmentSummary(iGun, stack)
        val aimingPathSummary = collectAimingPathSummary(gunModel, stack)
        val soundSummary = displaySummary?.soundKeys?.joinToString(",")?.ifBlank { "none" } ?: "none"
        val details = buildString {
            append("gun=").append(gunId)
            append(" display=").append(displayId ?: "none")
            append(" runtime=").append(gunModel?.javaClass?.simpleName ?: "none")
            append(" stateMachine=").append(displaySummary?.stateMachineId ?: "none")
            append(" defaultType=").append(displaySummary?.defaultAnimationType ?: "none")
            append(" defaultAnimation=").append(displaySummary?.defaultAnimationId ?: "none")
            append(" sounds=").append(soundSummary)
            append(" smInitialized=").append(stateMachine?.isInitialized ?: false)
            append(" states=").append(stateNames)
            append(" runners=").append(runnerSummary)
            append(" attachments=").append(attachmentSummary)
            append(" aimingPath=").append(aimingPathSummary)
            append(" player=").append(player.name)
        }
        FocusedSmokeRuntime.markAnimationObserved(details)
        maybeDispatchSyntheticServerSound(player, gunId, displayId, displaySummary?.soundKeys.orEmpty())
    }

    @SubscribeEvent
    fun onWorldUnload(event: WorldEvent.Unload) {
        if (!FocusedSmokeRuntime.enabled || !event.world.isRemote) {
            return
        }
        resetClientState()
        FocusedSmokeRuntime.resetScenarioState()
    }

    private fun handleOutOfWorld(mc: Minecraft) {
        worldReadyAtMs = 0L
        when (step) {
            Step.COMPLETE,
            Step.FAILED -> {
                restorePauseOnLostFocus(mc)
                return
            }
            else -> Unit
        }
        if (!FocusedSmokeRuntime.autoWorldLaunchEnabled) {
            if (step == Step.WAIT_MENU) {
                transition(Step.WAIT_WORLD, "AUTO_WORLD_LAUNCH_SKIPPED autoWorld=false")
            }
            return
        }
        // 有些模组会在主菜单之前显示自己的首次启动界面，等一会儿就直接进入世界
        val menuReady = mc.currentScreen is GuiMainMenu || (step == Step.WAIT_MENU && mc.currentScreen != null && elapsedMs() > FOREIGN_MENU_TIMEOUT_MS)
        if (!worldLaunchRequested && menuReady) {
            val settings = WorldSettings(
                System.currentTimeMillis(),
                if (java.lang.Boolean.getBoolean("tacz.focusedSmoke.survival")) GameType.SURVIVAL else GameType.CREATIVE,
                true,
                false,
                WorldType.FLAT,
            ).enableCommands()
            worldLaunchRequested = true
            transition(
                Step.WAIT_WORLD,
                "AUTO_WORLD_LAUNCH folder=${FocusedSmokeRuntime.worldFolderName} world=${FocusedSmokeRuntime.worldDisplayName}"
            )
            mc.launchIntegratedServer(FocusedSmokeRuntime.worldFolderName, FocusedSmokeRuntime.worldDisplayName, settings)
            return
        }
        if (step == Step.WAIT_WORLD && elapsedMs() > WORLD_LOAD_TIMEOUT_MS) {
            FocusedSmokeRuntime.markFailure("world_load_timeout")
            step = Step.FAILED
        }
    }

    private fun handleWaitGear(player: EntityPlayerSP) {
        val plan = FocusedSmokeRuntime.currentPlan() ?: run {
            FocusedSmokeRuntime.markFailure("no_regular_gun_plan")
            step = Step.FAILED
            return
        }
        ensureHoldingGun(player, plan.regularGunId, preferredSlot = 0)
        if (FocusedSmokeRuntime.serverGearReady && holdsGun(player, plan.regularGunId)) {
            transition(
                Step.WAIT_BASELINE,
                "CLIENT_GEAR_READY regularGun=${plan.regularGunId} explosiveGun=${plan.explosiveGunId ?: "none"}"
            )
            return
        }
        if (elapsedMs() > GEAR_TIMEOUT_MS) {
            FocusedSmokeRuntime.markFailure("gear_not_prepared")
            step = Step.FAILED
        }
    }

    private fun handleWaitBaseline(player: EntityPlayerSP) {
        val plan = FocusedSmokeRuntime.currentPlan() ?: run {
            FocusedSmokeRuntime.markFailure("no_regular_gun_plan")
            step = Step.FAILED
            return
        }
        ensureHoldingGun(player, plan.regularGunId, preferredSlot = 0)
        if (elapsedMs() < BASELINE_DELAY_MS) {
            return
        }
        val operator = IGunOperator.fromLivingEntity(player)
        transition(
            Step.WAIT_FIRST_RENDER,
            "BASELINE_READY baseTimestamp=${operator.getDataHolder().baseTimestamp} drawCooldown=${operator.getSynDrawCoolDown()}"
        )
    }

    private fun handleWaitFirstRender(player: EntityPlayerSP) {
        if (FocusedSmokeRuntime.animationObserved) {
            transition(nextPostAnimationStep(), "ANIMATION_GATE_OPEN")
            return
        }
        if (!animationTimeoutLogged && elapsedMs() > ANIMATION_WAIT_MS) {
            animationTimeoutLogged = true
            FocusedSmokeRuntime.markRegularShootResult("ANIMATION_PENDING_TIMEOUT", currentGunId(player) ?: return)
            transition(nextPostAnimationStep(), "ANIMATION_WAIT_TIMEOUT continue_to_inspect_check=true")
        }
    }

    private fun handleAttemptLeftClickSuppression(player: EntityPlayerSP) {
        val mc = Minecraft.getMinecraft()
        val probePos = findLeftClickProbeBlock(player) ?: run {
            FocusedSmokeRuntime.markFailure("left_click_probe_block_missing")
            step = Step.FAILED
            return
        }
        val originalState = player.world.getBlockState(probePos)
        val insertedTemporaryBlock = player.world.isAirBlock(probePos)
        if (insertedTemporaryBlock && !player.world.setBlockState(probePos, Blocks.STONE.defaultState)) {
            FocusedSmokeRuntime.markFailure("left_click_probe_block_place_failed")
            step = Step.FAILED
            return
        }
        val probeState = player.world.getBlockState(probePos)

        val minecraftInvoker = mc as? MinecraftInvoker
        if (minecraftInvoker == null) {
            if (insertedTemporaryBlock) {
                player.world.setBlockState(probePos, originalState)
            }
            FocusedSmokeRuntime.markFailure("left_click_probe_invoke_failed")
            step = Step.FAILED
            return
        }

        val originalHit = mc.objectMouseOver
        val originalSwing = player.isSwingInProgress
        val originalLeftClickCounter = minecraftInvoker.`tacz$getLeftClickCounter`()

        mc.objectMouseOver = RayTraceResult(Vec3d(probePos).add(0.5, 0.5, 0.5), EnumFacing.UP, probePos)
        minecraftInvoker.`tacz$setLeftClickCounter`(0)

        val invokeSucceeded = runCatching {
            minecraftInvoker.`tacz$invokeClickMouse`()
            minecraftInvoker.`tacz$invokeSendClickBlockToController`(true)
        }.isSuccess

        mc.objectMouseOver = originalHit
        minecraftInvoker.`tacz$setLeftClickCounter`(originalLeftClickCounter)
        mc.playerController?.resetBlockRemoving()

        val stateAfter = player.world.getBlockState(probePos)
        if (insertedTemporaryBlock) {
            player.world.setBlockState(probePos, originalState)
        }

        if (!invokeSucceeded) {
            FocusedSmokeRuntime.markFailure("left_click_probe_invoke_failed")
            step = Step.FAILED
            return
        }

        val blockChanged = stateAfter != probeState
        val hittingBlock = mc.playerController?.getIsHittingBlock() == true
        val swingStarted = player.isSwingInProgress && !originalSwing

        if (blockChanged || hittingBlock || swingStarted) {
            FocusedSmokeRuntime.markFailure(
                buildString {
                    append("left_click_not_suppressed")
                    append("_blockChanged=").append(blockChanged)
                    append("_hittingBlock=").append(hittingBlock)
                    append("_swing=").append(swingStarted)
                },
            )
            step = Step.FAILED
            return
        }

        FocusedSmokeRuntime.markLeftClickSuppressed(
            "target=$probePos block=${probeState.block.registryName} swing=$swingStarted hittingBlock=$hittingBlock temporary=$insertedTemporaryBlock",
        )
        transition(nextPostSuppressionStep(), "LEFT_CLICK_SUPPRESSED target=$probePos")
    }

    private fun handleAttemptRefit(player: EntityPlayerSP) {
        val plan = FocusedSmokeRuntime.currentPlan() ?: run {
            FocusedSmokeRuntime.markFailure("no_regular_gun_plan")
            step = Step.FAILED
            return
        }
        ensureHoldingGun(player, plan.regularGunId, preferredSlot = 0)
        val stack = player.heldItemMainhand
        if (!holdsGun(player, plan.regularGunId)) {
            if (elapsedMs() > GEAR_TIMEOUT_MS) {
                FocusedSmokeRuntime.markFailure("regular_gun_lost_before_refit")
                step = Step.FAILED
            }
            return
        }
        if (!LegacyGunRefitRuntime.canOpenRefit(stack)) {
            if (elapsedMs() > GEAR_TIMEOUT_MS) {
                FocusedSmokeRuntime.markFailure("refit_screen_unavailable")
                step = Step.FAILED
            }
            return
        }
        val mc = Minecraft.getMinecraft()
        if (mc.currentScreen !is GunRefitScreen) {
            mc.displayGuiScreen(GunRefitScreen())
        }
        refitAttachmentItemsBefore = countAttachmentItems(player)
        transition(Step.WAIT_REFIT, "REFIT_SCREEN_OPEN gun=${plan.regularGunId}")
    }

    /** 截图用：选中槽位后、装配件前额外停留的时间 */
    private val refitHoldMs: Long
        get() = java.lang.Long.getLong("tacz.focusedSmoke.refitHoldMs", 0L)

    private var refitAttachmentItemsBefore: Int = 0

    private fun countAttachmentItems(player: EntityPlayerSP): Int =
        (0 until player.inventory.sizeInventory).sumOf { slot ->
            val stack = player.inventory.getStackInSlot(slot)
            if (stack.item is com.tacz.legacy.api.item.IAttachment) stack.count else 0
        }

    private fun handleWaitRefit(player: EntityPlayerSP) {
        val mc = Minecraft.getMinecraft()
        val refitScreen = mc.currentScreen as? GunRefitScreen
        if (refitScreen == null) {
            if (elapsedMs() > REFIT_PREVIEW_WAIT_MS + refitHoldMs * 2) {
                FocusedSmokeRuntime.markFailure("refit_screen_unavailable")
                step = Step.FAILED
            }
            return
        }
        if (!refitPropertiesToggleTriggered && elapsedMs() >= REFIT_TOGGLE_DELAY_MS) {
            refitPropertiesToggleTriggered = true
            val hidden = RefitScreenDriver.toggleProperties(refitScreen)
            TACZLegacy.logger.info("[FocusedSmoke] REFIT_PROPERTIES_TOGGLE hidden={}", hidden)
            // 有停留时间时保持属性图展开，便于截图检查
            val restored = if (refitHoldMs > 0L) hidden else RefitScreenDriver.toggleProperties(refitScreen)
            TACZLegacy.logger.info("[FocusedSmoke] REFIT_PROPERTIES_TOGGLE hidden={}", restored)
        }
        if (!refitFocusTriggered && elapsedMs() >= REFIT_FOCUS_DELAY_MS) {
            refitFocusTriggered = true
            val selectedType = RefitScreenDriver.selectType(refitScreen, player)
            if (selectedType == null) {
                TACZLegacy.logger.info(
                    "[FocusedSmoke] REFIT_SLOT_FOCUS_SKIPPED gun={} reason=no_available_slot",
                    currentGunId(player),
                )
            } else {
                TACZLegacy.logger.info(
                    "[FocusedSmoke] REFIT_SLOT_FOCUS gun={} type={}",
                    currentGunId(player),
                    selectedType.serializedName,
                )
            }
        }
        if (!refitInstallTriggered && elapsedMs() >= REFIT_INSTALL_DELAY_MS + refitHoldMs) {
            refitInstallTriggered = true
            refitExpectedAttachmentId = RefitScreenDriver.installCandidate(refitScreen, player)?.toString()
            if (refitExpectedAttachmentId == null) {
                TACZLegacy.logger.info(
                    "[FocusedSmoke] REFIT_ATTACHMENT_CLICK_SKIPPED gun={} reason=no_candidate",
                    currentGunId(player),
                )
            } else {
                TACZLegacy.logger.info(
                    "[FocusedSmoke] REFIT_ATTACHMENT_CLICK gun={} attachment={}",
                    currentGunId(player),
                    refitExpectedAttachmentId,
                )
            }
        }
        if (!refitInstallVerified && refitExpectedAttachmentId != null && elapsedMs() >= REFIT_INSTALL_VERIFY_DELAY_MS + refitHoldMs) {
            val installedId = RefitScreenDriver.selectedAttachmentId(refitScreen, player)?.toString()
            if (installedId == refitExpectedAttachmentId) {
                refitInstallVerified = true
                val installed = (player.heldItemMainhand.item as? IGun)?.getAttachment(player.heldItemMainhand, refitScreen.selectedType)
                TACZLegacy.logger.info(
                    "[FocusedSmoke] REFIT_ATTACHMENT_APPLIED gun={} attachment={} virtualOem={} inventoryAttachments={}->{}",
                    currentGunId(player),
                    installedId,
                    installed?.let(com.tacz.legacy.common.item.VirtualOemAttachment::isMarked) ?: false,
                    refitAttachmentItemsBefore,
                    countAttachmentItems(player),
                )
            }
        }
        if (!refitLaserPreviewTriggered && elapsedMs() >= REFIT_LASER_PREVIEW_DELAY_MS + refitHoldMs) {
            refitLaserPreviewTriggered = true
            val previewColor = RefitScreenDriver.dragLaserColor(refitScreen)
            if (previewColor == null) {
                TACZLegacy.logger.info(
                    "[FocusedSmoke] LASER_COLOR_PREVIEW_SKIPPED gun={} attachment={} reason=no_editable_laser",
                    currentGunId(player),
                    RefitScreenDriver.selectedAttachmentId(refitScreen, player) ?: "gun",
                )
            } else {
                TACZLegacy.logger.info(
                    "[FocusedSmoke] LASER_COLOR_PREVIEW gun={} attachment={} color=0x{}",
                    currentGunId(player),
                    RefitScreenDriver.selectedAttachmentId(refitScreen, player) ?: "gun",
                    String.format("%06X", previewColor and 0xFFFFFF),
                )
            }
        }
        if (elapsedMs() >= REFIT_PREVIEW_WAIT_MS + refitHoldMs * 2) {
            if (refitExpectedAttachmentId != null && !refitInstallVerified) {
                FocusedSmokeRuntime.markFailure("refit_attachment_not_applied")
                step = Step.FAILED
                return
            }
            mc.displayGuiScreen(null)
            if (FocusedSmokeRuntime.passAfterRefitEnabled && refitExpectedAttachmentId != null && refitInstallVerified) {
                FocusedSmokeRuntime.forcePass("refit_preview")
                transition(Step.COMPLETE, "REFIT_PREVIEW_COMPLETE gun=${currentGunId(player)}")
                return
            }
            transition(nextPostRefitStep(), "REFIT_PREVIEW_COMPLETE gun=${currentGunId(player)}")
        }
    }

    private fun handleAttemptInspect(player: EntityPlayerSP) {
        if (FocusedSmokeRuntime.skipInspectEnabled) {
            transition(nextPostInspectStep(), "INSPECT_SKIPPED enabled=true")
            return
        }
        val plan = FocusedSmokeRuntime.currentPlan() ?: run {
            FocusedSmokeRuntime.markFailure("no_regular_gun_plan")
            step = Step.FAILED
            return
        }
        ensureHoldingGun(player, plan.regularGunId, preferredSlot = 0)
        if (!holdsGun(player, plan.regularGunId)) {
            if (elapsedMs() > GEAR_TIMEOUT_MS) {
                FocusedSmokeRuntime.markFailure("regular_gun_lost_before_inspect")
                step = Step.FAILED
            }
            return
        }
        val stack = player.heldItemMainhand
        LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_INSPECT)
        transition(Step.WAIT_INSPECT, "INSPECT_TRIGGERED gun=${plan.regularGunId}")
    }

    private fun handleAttemptAds(player: EntityPlayerSP) {
        val plan = FocusedSmokeRuntime.currentPlan() ?: run {
            FocusedSmokeRuntime.markFailure("no_regular_gun_plan")
            step = Step.FAILED
            return
        }
        ensureHoldingGun(player, plan.regularGunId, preferredSlot = 0)
        val operator = IGunOperator.fromLivingEntity(player)
        if (!holdsGun(player, plan.regularGunId) || !canAttemptAim(operator)) {
            if (elapsedMs() > ADS_READY_WAIT_MS) {
                FocusedSmokeRuntime.markFailure("ads_not_ready")
                step = Step.FAILED
            }
            return
        }
        player.isSprinting = false
        FocusedSmokeRuntime.setForcedAimActive(true)
        setAimState(operator, true)
        transition(Step.WAIT_ADS, "ADS_TRIGGERED gun=${plan.regularGunId}")
    }

    private fun handleWaitAds(player: EntityPlayerSP) {
        val plan = FocusedSmokeRuntime.currentPlan() ?: run {
            FocusedSmokeRuntime.markFailure("no_regular_gun_plan")
            step = Step.FAILED
            return
        }
        ensureHoldingGun(player, plan.regularGunId, preferredSlot = 0)
        val stack = player.heldItemMainhand
        val operator = IGunOperator.fromLivingEntity(player)
        if (!holdsGun(player, plan.regularGunId)) {
            if (elapsedMs() > GEAR_TIMEOUT_MS) {
                FocusedSmokeRuntime.markFailure("regular_gun_lost_before_ads")
                step = Step.FAILED
            }
            return
        }
        player.isSprinting = false
        FocusedSmokeRuntime.setForcedAimActive(true)
        if (!operator.getSynIsAiming()) {
            setAimState(operator, true)
        }
        val aimingProgress = operator.getSynAimingProgress().coerceIn(0.0f, 1.0f)
        if (aimingProgress >= ADS_READY_THRESHOLD && handleZoomTest(player, stack)) {
            return
        }
        if (aimingProgress >= ADS_READY_THRESHOLD) {
            val gunModel = LegacyClientGunAnimationDriver.resolveDisplayInstance(stack)?.gunModel
            val nextStep = if (FocusedSmokeRuntime.passAfterAimEnabled) Step.COMPLETE else nextPostAimStep()
            val marker = buildString {
                append("ADS_READY gun=").append(plan.regularGunId)
                append(" aimingProgress=").append(String.format("%.3f", aimingProgress))
                append(" attachments=").append(collectAttachmentSummary(stack.item as IGun, stack))
                append(" aimingPath=").append(collectAimingPathSummary(gunModel, stack))
            }
            if (FocusedSmokeRuntime.passAfterAimEnabled) {
                FocusedSmokeRuntime.forcePass("ads_only")
            }
            transition(nextStep, marker)
            return
        }
        if (elapsedMs() > ADS_READY_WAIT_MS) {
            FocusedSmokeRuntime.markFailure("ads_timeout")
            step = Step.FAILED
        }
    }

    // ---- 倍率切换测试：瞄准完成后按下倍率键（走真实输入路径），确认瞄具倍率发生变化 ----
    private var zoomTestPhase: Int = 0
    private var zoomTestStartMs: Long = 0L
    private var zoomTestBefore: Float = 0f
    private var zoomTestPresses: Int = 0

    /** @return true 表示测试仍在进行，本 tick 不要推进步骤 */
    private fun handleZoomTest(player: EntityPlayerSP, stack: net.minecraft.item.ItemStack): Boolean {
        if (!java.lang.Boolean.getBoolean("tacz.focusedSmoke.zoomTest") || zoomTestPhase >= 4) {
            return false
        }
        val mc = Minecraft.getMinecraft()
        val iGun = stack.item as? IGun ?: return false
        val zoomKey = com.tacz.legacy.client.input.LegacyKeyBindings.ZOOM
        when (zoomTestPhase) {
            0 -> {
                zoomTestBefore = iGun.getAimingZoom(stack)
                TACZLegacy.logger.info("[FocusedSmoke] ZOOM_TEST_BEGIN zoom={} scope={}", zoomTestBefore, iGun.getAttachmentId(stack, com.tacz.legacy.api.item.attachment.AttachmentType.SCOPE))
                // Xvfb 下窗口没有焦点，桥接层会跳过输入处理；测试期间视为有焦点
                mc.currentScreen = null
                mc.inGameHasFocus = true
                KeyBinding.setKeyBindState(zoomKey.keyCode, true)
                zoomTestStartMs = System.currentTimeMillis()
                zoomTestPhase = 1
            }
            1 -> {
                KeyBinding.setKeyBindState(zoomKey.keyCode, false)
                zoomTestPhase = 2
            }
            2 -> {
                val now = iGun.getAimingZoom(stack)
                if (now != zoomTestBefore) {
                    zoomTestPresses++
                    TACZLegacy.logger.info("[FocusedSmoke] ZOOM_TEST_CHANGED press={} zoom={}->{} afterMs={}", zoomTestPresses, zoomTestBefore, now, System.currentTimeMillis() - zoomTestStartMs)
                    if (zoomTestPresses >= 2) {
                        mc.inGameHasFocus = false
                        zoomTestPhase = 4
                    } else {
                        // 再按一次，确认会循环回到第一个倍率
                        zoomTestPhase = 0
                    }
                } else if (System.currentTimeMillis() - zoomTestStartMs > 3_000L) {
                    mc.inGameHasFocus = false
                    FocusedSmokeRuntime.markFailure("zoom_not_changed")
                    step = Step.FAILED
                    zoomTestPhase = 4
                }
            }
        }
        return zoomTestPhase < 4
    }

    private fun handleWaitInspect() {
        if (elapsedMs() > 4000L) {
            transition(
                nextPostInspectStep(),
                "INSPECT_COMPLETED wait=4000ms skipReload=${FocusedSmokeRuntime.skipReloadEnabled}",
            )
        }
    }

    private var fovTestDone: Boolean = false

    /** 持枪时视野倍率应只受飞行/冲刺影响，不受速度药水等移动速度属性影响 */
    private fun runFovTest(player: EntityPlayerSP) {
        if (fovTestDone || !java.lang.Boolean.getBoolean("tacz.focusedSmoke.fovTest")) {
            return
        }
        if (!player.isPotionActive(net.minecraft.init.MobEffects.SPEED)) {
            return
        }
        fovTestDone = true
        val withGun = player.fovModifier
        LegacyConfigManager.client.disableMovementAttributeFov = false
        val vanilla = player.fovModifier
        LegacyConfigManager.client.disableMovementAttributeFov = true
        val expected = (if (player.capabilities.isFlying) 1.1f else 1.0f) * (if (player.isSprinting) 1.15f else 1.0f)
        TACZLegacy.logger.info(
            "[FocusedSmoke] FOV_TEST withGun={} vanilla={} expected={} flying={} sprinting={}",
            withGun, vanilla, expected, player.capabilities.isFlying, player.isSprinting,
        )
        if (kotlin.math.abs(withGun - expected) > 1.0e-3f || vanilla <= withGun) {
            FocusedSmokeRuntime.markFailure("fov_not_fixed_${withGun}_${vanilla}")
            step = Step.FAILED
        }
    }

    private const val SWEEP_INSPECT_TICK: Int = 30
    private const val SWEEP_TICKS_PER_GUN: Int = 55
    private const val SWEEP_RESTORE_SETTLE_TICKS: Int = 40

    private var hurtTiltSent: Boolean = false

    /** 持枪时让服务端对玩家造成一次伤害，EntityRendererMixin 会记录被缩放后的受伤倾斜角度 */
    private fun runHurtTiltTest(player: EntityPlayerSP) {
        if (hurtTiltSent || !java.lang.Boolean.getBoolean("tacz.focusedSmoke.hurtTiltTest") || player.heldItemMainhand.item !is IGun) {
            return
        }
        val server = Minecraft.getMinecraft().integratedServer ?: return
        hurtTiltSent = true
        val playerId = player.uniqueID
        server.addScheduledTask {
            val serverPlayer = server.playerList.getPlayerByUUID(playerId) ?: return@addScheduledTask
            // 进入世界后的短暂无敌期内伤害会被忽略，这里用越过无敌的伤害源
            val hurt = serverPlayer.attackEntityFrom(net.minecraft.util.DamageSource.OUT_OF_WORLD, 1.0f)
            TACZLegacy.logger.info("[FocusedSmoke] HURT_TILT_DAMAGE applied={}", hurt)
        }
    }

    // ---- 枪械巡检：依次手持枪包里的每把枪，等抽枪动画后触发检视，记录显示实例/状态机状态。
    //      渲染或脚本异常由 Forge 事件总线记录在日志里，按 GUN_SWEEP_BEGIN 分段归属到具体枪械 ----
    private var sweepIndex: Int = -1
    private var sweepTicks: Int = 0
    private var sweepIds: List<net.minecraft.util.ResourceLocation> = emptyList()
    private var sweepInspect: Boolean = false
    private var sweepDone: Boolean = false
    private var sweepRestoredTicks: Int = 0

    private fun runGunSweep(player: EntityPlayerSP): Boolean {
        if (!java.lang.Boolean.getBoolean("tacz.focusedSmoke.gunSweep")) {
            return false
        }
        if (sweepDone) {
            // 等服务端把常规测试用的枪放回手上并完成抽枪，再交还给后续测试
            val regular = FocusedSmokeRuntime.currentPlan()?.regularGunId ?: return false
            val held = player.heldItemMainhand
            if ((held.item as? IGun)?.getGunId(held) != regular) {
                return ++sweepTicks < 100
            }
            return ++sweepRestoredTicks < SWEEP_RESTORE_SETTLE_TICKS
        }
        val server = Minecraft.getMinecraft().integratedServer ?: return false
        if (sweepIndex < 0) {
            sweepIds = com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry.getSnapshot().guns.keys.toList()
            sweepIndex = 0
            sweepTicks = 0
            TACZLegacy.logger.info("[FocusedSmoke] GUN_SWEEP_START count={}", sweepIds.size)
            giveSweepGun(server, player, sweepIds[0])
            return true
        }
        sweepTicks++
        val gunId = sweepIds[sweepIndex]
        val stack = player.heldItemMainhand
        if (sweepTicks == SWEEP_INSPECT_TICK) {
            sweepInspect = LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_INSPECT)
        }
        if (sweepTicks < SWEEP_TICKS_PER_GUN) {
            return true
        }
        val display = LegacyClientGunAnimationDriver.resolveDisplayInstance(stack)
        val heldId = (stack.item as? IGun)?.getGunId(stack)
        TACZLegacy.logger.info(
            "[FocusedSmoke] GUN_SWEEP_RESULT gun={} held={} display={} stateMachine={} inspect={}",
            gunId,
            heldId == gunId,
            display != null,
            display?.animationStateMachine?.isInitialized ?: false,
            sweepInspect,
        )
        sweepIndex++
        sweepTicks = 0
        sweepInspect = false
        if (sweepIndex >= sweepIds.size) {
            sweepDone = true
            TACZLegacy.logger.info("[FocusedSmoke] GUN_SWEEP_DONE count={}", sweepIds.size)
            // 恢复常规测试用的枪（少装一发，后续换弹测试才能触发）
            FocusedSmokeRuntime.currentPlan()?.regularGunId?.let { giveSweepGun(server, player, it, fullyLoaded = false) }
            return true
        }
        giveSweepGun(server, player, sweepIds[sweepIndex])
        return true
    }

    private fun giveSweepGun(
        server: net.minecraft.server.MinecraftServer,
        player: EntityPlayerSP,
        gunId: net.minecraft.util.ResourceLocation,
        fullyLoaded: Boolean = true,
    ) {
        TACZLegacy.logger.info("[FocusedSmoke] GUN_SWEEP_BEGIN gun={}", gunId)
        val playerId = player.uniqueID
        server.addScheduledTask {
            val serverPlayer = server.playerList.getPlayerByUUID(playerId) ?: return@addScheduledTask
            val slot = serverPlayer.inventory.currentItem
            serverPlayer.inventory.setInventorySlotContents(slot, FocusedSmokeRuntime.createSweepGunStack(gunId, fullyLoaded))
        }
    }

    // ---- 枪包重载测试：单人游戏执行 /tacz reload，确认客户端显示资源也被重载（得到新的 GunDisplayInstance） ----
    private var packReloadPhase: Int = 0
    private var packReloadStartMs: Long = 0L
    private var packReloadBefore: Any? = null

    private fun runPackReloadTest(player: EntityPlayerSP): Boolean {
        if (packReloadPhase >= 2 || !java.lang.Boolean.getBoolean("tacz.focusedSmoke.packReloadTest")) {
            return false
        }
        val stack = player.heldItemMainhand
        if (stack.item !is IGun) {
            return false
        }
        if (packReloadPhase == 0) {
            val server = Minecraft.getMinecraft().integratedServer ?: return false
            packReloadBefore = LegacyClientGunAnimationDriver.resolveDisplayInstance(stack)
            packReloadStartMs = System.currentTimeMillis()
            packReloadPhase = 1
            server.addScheduledTask { server.commandManager.executeCommand(server, "tacz reload") }
            return true
        }
        val current = LegacyClientGunAnimationDriver.resolveDisplayInstance(stack)
        val elapsed = System.currentTimeMillis() - packReloadStartMs
        if (current != null && current !== packReloadBefore) {
            TACZLegacy.logger.info("[FocusedSmoke] PACK_RELOAD_CLIENT_ASSETS reloaded=true elapsedMs={}", elapsed)
            packReloadPhase = 2
            return false
        }
        if (elapsed > 15_000L) {
            TACZLegacy.logger.warn("[FocusedSmoke] PACK_RELOAD_CLIENT_ASSETS reloaded=false (display instance unchanged after {} ms)", elapsed)
            packReloadPhase = 2
            return false
        }
        return true
    }

    // ---- 趴下测试：按住趴下键（真实输入路径），确认进入爬行姿势（高度不足 1 格）且松开后站起 ----
    private var crawlTestPhase: Int = 0
    private var crawlTestStartMs: Long = 0L

    /** @return true 表示测试仍在进行 */
    private fun runCrawlTest(player: EntityPlayerSP): Boolean {
        if (!java.lang.Boolean.getBoolean("tacz.focusedSmoke.crawlTest") || crawlTestPhase >= 3 || player.heldItemMainhand.item !is IGun) {
            return false
        }
        val mc = Minecraft.getMinecraft()
        val crawlKey = com.tacz.legacy.client.input.LegacyKeyBindings.CRAWL
        val operator = IGunOperator.fromLivingEntity(player)
        // Xvfb 下窗口没有焦点，桥接层会跳过输入处理；测试期间视为有焦点
        mc.currentScreen = null
        mc.inGameHasFocus = true
        val elapsed = System.currentTimeMillis() - crawlTestStartMs
        when (crawlTestPhase) {
            0 -> {
                KeyBinding.setKeyBindState(crawlKey.keyCode, true)
                crawlTestStartMs = System.currentTimeMillis()
                crawlTestPhase = 1
                TACZLegacy.logger.info("[FocusedSmoke] CRAWL_TEST_BEGIN height={} aquaAcrobatics={}", player.height,
                    com.tacz.legacy.integration.aquaacrobatics.AquaAcrobaticsCompat.isLoaded)
            }
            1 -> {
                KeyBinding.setKeyBindState(crawlKey.keyCode, true)
                if (operator.getDataHolder().isCrawling && player.height < 1.0f) {
                    TACZLegacy.logger.info("[FocusedSmoke] CRAWL_TEST_DOWN height={} eyeHeight={} afterMs={}", player.height, player.getEyeHeight(), elapsed)
                    KeyBinding.setKeyBindState(crawlKey.keyCode, false)
                    crawlTestStartMs = System.currentTimeMillis()
                    crawlTestPhase = 2
                } else if (elapsed > 3_000L) {
                    KeyBinding.setKeyBindState(crawlKey.keyCode, false)
                    mc.inGameHasFocus = false
                    FocusedSmokeRuntime.markFailure("crawl_not_entered_height${player.height}_crawling${operator.getDataHolder().isCrawling}")
                    step = Step.FAILED
                    crawlTestPhase = 3
                }
            }
            2 -> {
                if (!operator.getDataHolder().isCrawling && player.height > 1.5f) {
                    TACZLegacy.logger.info("[FocusedSmoke] CRAWL_TEST_UP height={} afterMs={}", player.height, elapsed)
                    mc.inGameHasFocus = false
                    crawlTestPhase = 3
                } else if (elapsed > 3_000L) {
                    mc.inGameHasFocus = false
                    FocusedSmokeRuntime.markFailure("crawl_not_exited_height${player.height}")
                    step = Step.FAILED
                    crawlTestPhase = 3
                }
            }
        }
        return crawlTestPhase < 3
    }

    // ---- 配置界面测试：模拟一次 Alt+T 按下，确认打开配置界面；再改一个值并“完成”，确认写回磁盘并生效 ----
    private var configTestPhase: Int = 0
    private var configTestStartMs: Long = 0L

    /** @return true 表示测试仍在进行 */
    private fun runConfigScreenTest(): Boolean {
        if (!java.lang.Boolean.getBoolean("tacz.focusedSmoke.configScreenTest") || configTestPhase >= 3) {
            return false
        }
        val mc = Minecraft.getMinecraft()
        val key = com.tacz.legacy.client.input.LegacyKeyBindings.OPEN_CONFIG
        when (configTestPhase) {
            0 -> {
                mc.currentScreen = null
                mc.inGameHasFocus = true
                // Alt 修饰键无法在 Xvfb 下真实按住，这里直接累加一次按下计数，走桥接层的真实处理路径
                HarnessAccess.pressKey(key)
                configTestStartMs = System.currentTimeMillis()
                configTestPhase = 1
            }
            1 -> {
                val screen = mc.currentScreen
                if (screen is com.tacz.legacy.client.gui.config.LegacyConfigScreen) {
                    TACZLegacy.logger.info("[FocusedSmoke] CONFIG_TEST_OPENED key={} elements={}", key.displayName,
                        screen.configElements.joinToString { "${it.name}(${it.childElements?.size ?: 0})" })
                    configTestStartMs = System.currentTimeMillis()
                    configTestPhase = 2
                } else if (System.currentTimeMillis() - configTestStartMs > 3_000L) {
                    mc.inGameHasFocus = false
                    FocusedSmokeRuntime.markFailure("config_screen_not_opened")
                    step = Step.FAILED
                    configTestPhase = 3
                }
            }
            2 -> if (System.currentTimeMillis() - configTestStartMs > 3_000L) {
                // 停留 3 秒供截图，然后模拟在界面里修改并点“完成”
                val cfg = com.tacz.legacy.common.config.LegacyConfigManager.configsForGui().first { it.first == "client" }.second
                val property = cfg.getCategory("render").get("GunHurtBobMultiplier")
                val before = com.tacz.legacy.common.config.LegacyConfigManager.client.gunHurtBobMultiplier
                property.set(0.5)
                net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                    net.minecraftforge.fml.client.event.ConfigChangedEvent.OnConfigChangedEvent(TACZLegacy.MOD_ID, null, true, false)
                )
                val after = com.tacz.legacy.common.config.LegacyConfigManager.client.gunHurtBobMultiplier
                val file = java.io.File(com.tacz.legacy.common.config.LegacyConfigManager.getModConfigDirectory(),
                    com.tacz.legacy.common.config.LegacyConfigManager.CLIENT_FILE_NAME)
                val saved = file.readLines().any { it.trim() == "S:GunHurtBobMultiplier=0.5" }
                TACZLegacy.logger.info("[FocusedSmoke] CONFIG_TEST_SAVED before={} after={} savedToDisk={}", before, after, saved)
                property.set(0.1)
                net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                    net.minecraftforge.fml.client.event.ConfigChangedEvent.OnConfigChangedEvent(TACZLegacy.MOD_ID, null, true, false)
                )
                mc.displayGuiScreen(null)
                mc.inGameHasFocus = false
                if (after != 0.5 || !saved) {
                    FocusedSmokeRuntime.markFailure("config_screen_not_saved")
                    step = Step.FAILED
                }
                configTestPhase = 3
            }
        }
        return configTestPhase < 3
    }

    // ---- 物品提示预览：依次打开三组提示（枪/弹药盒、配件、Shift 支持枪械）供截图 ----

    private const val TOOLTIP_PHASES: Int = 5
    private var tooltipPhase: Int = 0
    private var tooltipPhaseStartMs: Long = 0L
    private var tooltipSavedGuiScale: Int = 0

    private class TooltipPreviewScreen(
        private val entries: List<Pair<net.minecraft.item.ItemStack, Pair<Int, Int>>>,
        private val icons: List<net.minecraft.item.ItemStack> = emptyList(),
    ) : net.minecraft.client.gui.GuiScreen() {
        override fun drawScreen(mouseX: Int, mouseY: Int, partialTicks: Float) {
            drawDefaultBackground()
            // 物品格图标（容量条、附魔光效）
            net.minecraft.client.renderer.RenderHelper.enableGUIStandardItemLighting()
            icons.forEachIndexed { index, stack ->
                val x = 10 + index * 22
                val y = height - 40
                itemRender.renderItemAndEffectIntoGUI(stack, x, y)
                itemRender.renderItemOverlays(fontRenderer, stack, x, y)
            }
            net.minecraft.client.renderer.RenderHelper.disableStandardItemLighting()
            entries.forEach { (stack, pos) -> renderToolTip(stack, pos.first, pos.second) }
        }

        override fun doesGuiPauseGame(): Boolean = false
    }

    private fun runTooltipPreview(): Boolean {
        if (!java.lang.Boolean.getBoolean("tacz.focusedSmoke.tooltipPreview") || tooltipPhase >= TOOLTIP_PHASES + 1) {
            return false
        }
        val mc = Minecraft.getMinecraft()
        val now = System.currentTimeMillis()
        if (tooltipPhase != 0 && now - tooltipPhaseStartMs < 3_000L) {
            return true
        }
        tooltipPhase++
        tooltipPhaseStartMs = now
        if (tooltipPhase == 1) {
            tooltipSavedGuiScale = mc.gameSettings.guiScale
            mc.gameSettings.guiScale = 2
        }
        if (tooltipPhase >= TOOLTIP_PHASES + 1) {
            com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport.shiftDown = { net.minecraft.client.gui.GuiScreen.isShiftKeyDown() }
            mc.gameSettings.guiScale = tooltipSavedGuiScale
            mc.displayGuiScreen(null)
            mc.inGameHasFocus = false
            return false
        }
        fun attachment(path: String) = net.minecraft.item.ItemStack(com.tacz.legacy.common.item.LegacyItems.ATTACHMENT).also {
            com.tacz.legacy.common.item.LegacyItems.ATTACHMENT.setAttachmentId(it, net.minecraft.util.ResourceLocation("tacz", path))
        }
        val gunId = net.minecraft.util.ResourceLocation("tacz", "ak47")
        val entries = when (tooltipPhase) {
            1 -> listOf(FocusedSmokeRuntime.createSweepGunStack(gunId, true) to (0 to 30))
            2 -> {
                val box = net.minecraft.item.ItemStack(com.tacz.legacy.common.item.LegacyItems.AMMO_BOX)
                val boxItem = com.tacz.legacy.common.item.LegacyItems.AMMO_BOX
                GunDataAccessor.getGunData(gunId)?.ammoId?.let { boxItem.setAmmoId(box, it) }
                boxItem.setAmmoCount(box, 150)
                boxItem.setAmmoLevel(box, 1)
                listOf(box to (0 to 30))
            }
            3 -> listOf(attachment("muzzle_silencer_mirage") to (0 to 30), attachment("extended_mag_2") to (215 to 30))
            4 -> listOf(attachment("laser_lopro") to (0 to 30), attachment("scope_98k") to (215 to 30))
            else -> listOf(attachment("scope_acog_ta31") to (0 to 30))
        }
        com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport.shiftDown = if (tooltipPhase == TOOLTIP_PHASES) ({ true }) else ({ false })
        val icons = if (tooltipPhase == 2) {
            // 弹药盒：铁 1/4、铁 满、金 1/2、钻石 空、创造、全类型创造
            val boxItem = com.tacz.legacy.common.item.LegacyItems.AMMO_BOX
            val ammoId = GunDataAccessor.getGunData(gunId)?.ammoId
            fun box(level: Int, count: Int) = net.minecraft.item.ItemStack(boxItem).also {
                boxItem.setAmmoLevel(it, level)
                if (ammoId != null && count > 0) { boxItem.setAmmoId(it, ammoId); boxItem.setAmmoCount(it, count) }
            }
            val stackSize = ammoId?.let { TACZGunPackRuntimeRegistry.getSnapshot().ammos[it]?.stackSize } ?: 64
            val perLevel = stackSize * LegacyConfigManager.server.ammoBoxStackSize
            val creativeBox = box(0, 0).also { if (ammoId != null) boxItem.setAmmoId(it, ammoId); boxItem.setCreative(it, true) }
            val allType = net.minecraft.item.ItemStack(boxItem)
            val tabStacks = net.minecraft.util.NonNullList.create<net.minecraft.item.ItemStack>()
            boxItem.getSubItems(com.tacz.legacy.common.registry.LegacyCreativeTabs.OTHER, tabStacks)
            listOf(box(0, perLevel / 4), box(0, perLevel), box(1, perLevel), box(2, 0), creativeBox, tabStacks.lastOrNull() ?: allType)
        } else {
            emptyList()
        }
        mc.displayGuiScreen(TooltipPreviewScreen(entries, icons))
        TACZLegacy.logger.info("[FocusedSmoke] TOOLTIP_PREVIEW_{} items={}", tooltipPhase, entries.joinToString { it.first.displayName })
        return true
    }

    private fun handleAttemptReload(player: EntityPlayerSP) {
        runFovTest(player)
        runHurtTiltTest(player)
        if (runGunSweep(player)) {
            return
        }
        if (runPackReloadTest(player)) {
            return
        }
        if (runCrawlTest(player)) {
            return
        }
        if (runConfigScreenTest()) {
            return
        }
        if (runTooltipPreview()) {
            return
        }
        val plan = FocusedSmokeRuntime.currentPlan() ?: run {
            FocusedSmokeRuntime.markFailure("no_regular_gun_plan")
            step = Step.FAILED
            return
        }
        ensureHoldingGun(player, plan.regularGunId, preferredSlot = 0)
        if (!holdsGun(player, plan.regularGunId)) {
            if (elapsedMs() > GEAR_TIMEOUT_MS) {
                FocusedSmokeRuntime.markFailure("reload_gun_missing")
                step = Step.FAILED
            }
            return
        }
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: run {
            FocusedSmokeRuntime.markFailure("reload_item_not_gun")
            step = Step.FAILED
            return
        }
        if (iGun.useInventoryAmmo(stack)) {
            // 背包直读弹药的枪（如加特林）没有换弹流程
            transition(Step.ATTEMPT_REGULAR_SHOT, "RELOAD_SKIPPED reason=inventory_ammo gun=${iGun.getGunId(stack)}")
            return
        }
        val operator = IGunOperator.fromLivingEntity(player)
        if (operator.getSynDrawCoolDown() != 0L || operator.getSynReloadState().stateType.isReloading() || operator.getSynIsBolting()) {
            if (elapsedMs() > GEAR_TIMEOUT_MS) {
                FocusedSmokeRuntime.markFailure("reload_not_ready")
                step = Step.FAILED
            }
            return
        }
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(stack)) ?: run {
            FocusedSmokeRuntime.markFailure("reload_gun_data_missing")
            step = Step.FAILED
            return
        }
        val currentAmmo = iGun.getCurrentAmmoCount(stack)
        val emptyReload = currentAmmo <= 0 && !iGun.hasBulletInBarrel(stack)
        // 与 LivingEntityReload.defaultTickReload / 上游 TACZ 一致：cooldown 是从换弹开始计算的累计时间，
        // 换弹总时长为 max(feed, cooldown)，而不是两者之和
        val expectedMs = if (emptyReload) {
            (maxOf(gunData.emptyReloadFeedingTimeS, gunData.emptyReloadFinishingTimeS) * 1000.0).toLong()
        } else {
            (maxOf(gunData.reloadFeedingTimeS, gunData.reloadFinishingTimeS) * 1000.0).toLong()
        }
        val before = operator.getSynReloadState().stateType
        operator.reload()
        if (before == operator.getSynReloadState().stateType) {
            if (elapsedMs() > GEAR_TIMEOUT_MS) {
                FocusedSmokeRuntime.markFailure("reload_not_started")
                step = Step.FAILED
            }
            return
        }
        TACZNetworkHandler.sendToServer(ClientMessagePlayerReload())
        LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_RELOAD)
        reloadStartedAtMs = System.currentTimeMillis()
        reloadCompletedAtMs = -1L
        // 由数据脚本 tick_reload 驱动的换弹（如逐发装填的霰弹枪）时长由脚本参数决定，无法用 feed/cooldown 推算
        reloadTimingScripted = GunScriptHooks.find(gunData, "tick_reload") != null
        reloadStartAmmo = currentAmmo
        reloadStartInventoryAmmo = countInventoryAmmo(player, stack)
        expectedReloadDurationMs = expectedMs
        reloadGunId = iGun.getGunId(stack).toString()
        transition(
            Step.WAIT_RELOAD,
            "RELOAD_STARTED gun=${reloadGunId} state=${operator.getSynReloadState().stateType} expectedMs=$expectedReloadDurationMs empty=$emptyReload currentAmmo=$currentAmmo"
        )
    }

    private var reloadSprintSpamTick: Int = 0
    private var reloadSprintObserved: Boolean = false
    private var savedMovementInput: net.minecraft.util.MovementInput? = null
    private var spamForwardDown: Boolean = false

    /** Xvfb 下模拟按键无法驱动原版移动输入，测试期间用固定的“前进”输入代替 */
    private val spamMovementInput = object : net.minecraft.util.MovementInput() {
        override fun updatePlayerMoveState() {
            moveStrafe = 0.0f
            moveForward = if (spamForwardDown) 1.0f else 0.0f
            forwardKeyDown = spamForwardDown
        }
    }

    /** 换弹期间反复按下/松开前进键与冲刺键，模拟玩家边换弹边乱按移动键 */
    private fun spamSprintKeys(player: EntityPlayerSP, release: Boolean) {
        val mc = Minecraft.getMinecraft()
        val settings = mc.gameSettings
        if (release) {
            KeyBinding.setKeyBindState(settings.keyBindForward.keyCode, false)
            KeyBinding.setKeyBindState(settings.keyBindSprint.keyCode, false)
            mc.inGameHasFocus = false
            savedMovementInput?.let { player.movementInput = it }
            savedMovementInput = null
            player.isSprinting = false
            return
        }
        if (savedMovementInput == null) {
            savedMovementInput = player.movementInput
            player.movementInput = spamMovementInput
        }
        // Xvfb 下窗口没有焦点，LegacyClientPlayerGunBridge 会跳过输入处理；测试期间视为游戏内有焦点
        mc.inGameHasFocus = true
        val phase = reloadSprintSpamTick++ % 11
        val down = phase < 8
        spamForwardDown = down
        KeyBinding.setKeyBindState(settings.keyBindForward.keyCode, down)
        KeyBinding.setKeyBindState(settings.keyBindSprint.keyCode, down)
        if (down) {
            // 与原版按住冲刺键时 EntityPlayerSP.onLivingUpdate 的处理相同
            player.isSprinting = true
        }
        if (player.isSprinting) {
            reloadSprintObserved = true
        }
        TACZLegacy.logger.info("[FocusedSmoke] SPRINT_SPAM_TICK tick={} down={} moveForward={} sprinting={} focus={} reload={}", reloadSprintSpamTick, down, player.movementInput.moveForward, player.isSprinting, mc.inGameHasFocus, IGunOperator.fromLivingEntity(player).getSynReloadState().stateType)
    }

    // ---- 暂停测试：换弹中打开暂停菜单，枪械时间应停住，换弹结束时间顺延暂停的时长 ----
    private var reloadPauseStartedAtMs: Long = -1L
    private var reloadPauseDone: Boolean = false

    private fun handleReloadPauseTest(player: EntityPlayerSP, operator: IGunOperator): Boolean {
        if (reloadPauseDone || !java.lang.Boolean.getBoolean("tacz.focusedSmoke.pauseTest")) {
            return false
        }
        val mc = Minecraft.getMinecraft()
        val now = System.currentTimeMillis()
        if (reloadPauseStartedAtMs < 0L) {
            if (!operator.getSynReloadState().stateType.isReloading() || now - reloadStartedAtMs < 500L) {
                return false
            }
            mc.displayGuiScreen(net.minecraft.client.gui.GuiIngameMenu())
            reloadPauseStartedAtMs = now
            TACZLegacy.logger.info("[FocusedSmoke] PAUSE_TEST_BEGIN reloadElapsedMs={}", now - reloadStartedAtMs)
            return true
        }
        if (now - reloadPauseStartedAtMs < PAUSE_TEST_DURATION_MS) {
            return true
        }
        val pausedObserved = mc.isGamePaused
        val stillReloading = operator.getSynReloadState().stateType.isReloading()
        val animationPlaying = LegacyClientGunAnimationDriver.isReloadAnimationPlaying(player.heldItemMainhand)
        mc.displayGuiScreen(null)
        reloadPauseDone = true
        val pausedMs = now - reloadPauseStartedAtMs
        // 暂停期间枪械时间不前进：换弹应顺延同样的时长
        expectedReloadDurationMs += pausedMs
        TACZLegacy.logger.info(
            "[FocusedSmoke] PAUSE_TEST_END pausedMs={} gamePaused={} stillReloading={} reloadAnimationPlaying={}",
            pausedMs, pausedObserved, stillReloading, animationPlaying,
        )
        if (!pausedObserved || !stillReloading || !animationPlaying) {
            FocusedSmokeRuntime.markFailure("pause_test_time_not_frozen")
            step = Step.FAILED
        }
        return true
    }

    // ---- 换弹打断测试：换弹中按住开火（逐发装填的霰弹枪应在当前这发装完后停下，弹匣不会装满） ----
    private var reloadInterruptSentAtMs: Long = -1L
    private var reloadInterruptDone: Boolean = false
    private var reloadInterruptEndedAtMs: Long = -1L

    private fun handleReloadInterruptTest(player: EntityPlayerSP, operator: IGunOperator): Boolean {
        if (reloadInterruptDone || !java.lang.Boolean.getBoolean("tacz.focusedSmoke.reloadInterrupt")) {
            return false
        }
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: return false
        if (operator.getSynReloadState().stateType.isReloading()) {
            if (System.currentTimeMillis() - reloadStartedAtMs < RELOAD_INTERRUPT_DELAY_MS) {
                return true
            }
            if (reloadInterruptSentAtMs < 0L) {
                reloadInterruptSentAtMs = System.currentTimeMillis()
                TACZLegacy.logger.info("[FocusedSmoke] RELOAD_INTERRUPT_SENT ammo={}", iGun.getCurrentAmmoCount(stack))
            }
            // 与按住开火键相同：每 tick 请求一次打断
            LegacyClientPlayerGunBridge.interruptReload(player)
            if (System.currentTimeMillis() - reloadInterruptSentAtMs > 5_000L) {
                FocusedSmokeRuntime.markFailure("reload_interrupt_never_finished")
                step = Step.FAILED
            }
            return true
        }
        if (reloadInterruptSentAtMs < 0L) {
            return false
        }
        if (reloadInterruptEndedAtMs < 0L) {
            reloadInterruptEndedAtMs = System.currentTimeMillis()
        }
        // 弹药数由服务端同步回来，稍等再比较
        if (System.currentTimeMillis() - reloadInterruptSentAtMs < 1_500L) {
            return true
        }
        reloadInterruptDone = true
        val ammoAfter = iGun.getCurrentAmmoCount(stack)
        val capacity = com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime.computeAmmoCapacity(stack)
        TACZLegacy.logger.info(
            "[FocusedSmoke] RELOAD_INTERRUPT_RESULT ammo={}->{} barrel={} capacity={} afterStartMs={} endedAfterInterruptMs={}",
            reloadStartAmmo, ammoAfter, iGun.hasBulletInBarrel(stack), capacity,
            reloadInterruptSentAtMs - reloadStartedAtMs, reloadInterruptEndedAtMs - reloadInterruptSentAtMs,
        )
        if (ammoAfter >= capacity || reloadInterruptEndedAtMs - reloadInterruptSentAtMs > 1_000L) {
            FocusedSmokeRuntime.markFailure("reload_interrupt_ignored")
            step = Step.FAILED
            return true
        }
        return false
    }

    // ---- 换弹取消测试：换弹进行到一半时由服务端拒绝，客户端应取消换弹并停止换弹动画 ----
    private var reloadCompletedAtMs: Long = -1L
    private var reloadCancelDone: Boolean = false
    private var reloadCancelSentAtMs: Long = -1L

    private fun handleReloadCancelTest(player: EntityPlayerSP, operator: IGunOperator): Boolean {
        if (reloadCancelDone || !java.lang.Boolean.getBoolean("tacz.focusedSmoke.reloadCancel")) {
            return false
        }
        val stack = player.heldItemMainhand
        if (reloadCancelSentAtMs < 0L) {
            if (System.currentTimeMillis() - reloadStartedAtMs < 500L) {
                return false
            }
            val playingBefore = LegacyClientGunAnimationDriver.isReloadAnimationPlaying(stack)
            TACZLegacy.logger.info("[FocusedSmoke] RELOAD_CANCEL_SENT animationPlaying={} state={}", playingBefore, operator.getSynReloadState().stateType)
            if (!playingBefore) {
                FocusedSmokeRuntime.markFailure("reload_cancel_no_animation_before")
                step = Step.FAILED
                return true
            }
            val server = Minecraft.getMinecraft().integratedServer ?: run {
                FocusedSmokeRuntime.markFailure("reload_cancel_no_server")
                step = Step.FAILED
                return true
            }
            val playerId = player.uniqueID
            server.addScheduledTask {
                val serverPlayer = server.playerList.getPlayerByUUID(playerId) ?: return@addScheduledTask
                IGunOperator.fromLivingEntity(serverPlayer).forceCancelReload()
                TACZNetworkHandler.sendToPlayer(com.tacz.legacy.common.network.message.event.ServerMessageReloadRejected(), serverPlayer)
            }
            reloadCancelSentAtMs = System.currentTimeMillis()
            return true
        }
        if (operator.getSynReloadState().stateType.isReloading()) {
            if (System.currentTimeMillis() - reloadCancelSentAtMs > 2_000L) {
                FocusedSmokeRuntime.markFailure("reload_cancel_state_not_cleared")
                step = Step.FAILED
            }
            return true
        }
        val playingAfter = LegacyClientGunAnimationDriver.isReloadAnimationPlaying(stack)
        TACZLegacy.logger.info("[FocusedSmoke] RELOAD_CANCEL_RESULT animationPlaying={} afterMs={}", playingAfter, System.currentTimeMillis() - reloadCancelSentAtMs)
        if (playingAfter) {
            FocusedSmokeRuntime.markFailure("reload_cancel_animation_still_playing")
            step = Step.FAILED
            return true
        }
        reloadCancelDone = true
        // 取消后重新走一遍正常换弹，确认取消不会影响之后的换弹
        transition(Step.ATTEMPT_RELOAD, "RELOAD_CANCEL_OK retry_reload")
        return true
    }

    // ---- 卸弹测试：换弹完成后卸弹，确认弹匣/膛内清空、子弹退回背包，且卸弹后不会被自动换弹立刻装回 ----
    private var unloadTestPhase: Int = 0
    private var unloadTestStartMs: Long = 0L
    private var unloadLoadedBefore: Int = 0
    private var unloadInventoryBefore: Int = 0

    private fun loadedAmmo(stack: net.minecraft.item.ItemStack): Int {
        val iGun = stack.item as? IGun ?: return -1
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(stack)) ?: return -1
        return com.tacz.legacy.common.entity.shooter.LivingEntityUnload.loadedAmmoCount(iGun, stack, gunData)
    }

    /** @return true 表示卸弹测试仍在进行 */
    private fun handleUnloadTest(player: EntityPlayerSP, operator: IGunOperator): Boolean {
        if (unloadTestPhase !in 1..3) {
            return false
        }
        val stack = player.heldItemMainhand
        val elapsed = System.currentTimeMillis() - unloadTestStartMs
        when (unloadTestPhase) {
            1 -> if (elapsed >= 500L) {
                unloadLoadedBefore = loadedAmmo(stack)
                unloadInventoryBefore = countInventoryAmmo(player, stack)
                // 打开自动换弹，确认卸弹后会被暂停
                LegacyConfigManager.client.autoReload = true
                val sent = com.tacz.legacy.client.gameplay.LegacyClientPlayerGunBridge.requestUnload(player, operator)
                TACZLegacy.logger.info("[FocusedSmoke] UNLOAD_TEST_SENT sent={} loaded={} inventory={}", sent, unloadLoadedBefore, unloadInventoryBefore)
                if (!sent) {
                    FocusedSmokeRuntime.markFailure("unload_request_rejected")
                    step = Step.FAILED
                    return true
                }
                unloadTestPhase = 2
                unloadTestStartMs = System.currentTimeMillis()
            }
            2 -> {
                val loaded = loadedAmmo(stack)
                val inventory = countInventoryAmmo(player, stack)
                if (loaded == 0 && inventory > unloadInventoryBefore) {
                    TACZLegacy.logger.info(
                        "[FocusedSmoke] UNLOAD_TEST_RESULT loaded={}->{} inventory={}->{} afterMs={}",
                        unloadLoadedBefore, loaded, unloadInventoryBefore, inventory, elapsed,
                    )
                    if (inventory - unloadInventoryBefore != unloadLoadedBefore) {
                        FocusedSmokeRuntime.markFailure("unload_ammo_mismatch_${unloadLoadedBefore}_${inventory - unloadInventoryBefore}")
                        step = Step.FAILED
                        return true
                    }
                    unloadTestPhase = 3
                    unloadTestStartMs = System.currentTimeMillis()
                } else if (elapsed > 3_000L) {
                    FocusedSmokeRuntime.markFailure("unload_not_applied_loaded${loaded}_inventory${inventory}")
                    step = Step.FAILED
                }
            }
            3 -> {
                if (operator.getSynReloadState().stateType.isReloading()) {
                    FocusedSmokeRuntime.markFailure("unload_auto_reload_not_suppressed")
                    step = Step.FAILED
                    return true
                }
                if (elapsed >= 1_500L) {
                    LegacyConfigManager.client.autoReload = false
                    TACZLegacy.logger.info("[FocusedSmoke] UNLOAD_TEST_OK autoReloadSuppressedMs={}", elapsed)
                    unloadTestPhase = 4
                    reloadCompletedAtMs = -1L
                    transition(Step.ATTEMPT_RELOAD, "UNLOAD_TEST_DONE retry_reload")
                }
            }
        }
        return true
    }

    private fun handleWaitReload(player: EntityPlayerSP) {
        val operator = IGunOperator.fromLivingEntity(player)
        if (handleUnloadTest(player, operator)) {
            return
        }
        if (handleReloadCancelTest(player, operator)) {
            return
        }
        if (handleReloadInterruptTest(player, operator)) {
            return
        }
        if (handleReloadPauseTest(player, operator)) {
            return
        }
        val sprintSpam = java.lang.Boolean.getBoolean("tacz.focusedSmoke.reloadSprintSpam")
        if (sprintSpam && operator.getSynReloadState().stateType.isReloading()) {
            spamSprintKeys(player, release = false)
        }
        if (!operator.getSynReloadState().stateType.isReloading()) {
            if (sprintSpam) {
                spamSprintKeys(player, release = true)
                val heldNow = player.heldItemMainhand
                val ammoNow = (heldNow.item as? IGun)?.getCurrentAmmoCount(heldNow) ?: -1
                TACZLegacy.logger.info(
                    "[FocusedSmoke] RELOAD_SPRINT_SPAM ticks={} sprintedDuringReload={} ammo={}->{}",
                    reloadSprintSpamTick, reloadSprintObserved, reloadStartAmmo, ammoNow,
                )
                if (ammoNow <= reloadStartAmmo) {
                    FocusedSmokeRuntime.markFailure("reload_sprint_spam_no_ammo_added")
                    step = Step.FAILED
                    return
                }
            }
            if (reloadCompletedAtMs < 0L) {
                reloadCompletedAtMs = System.currentTimeMillis()
                TACZLegacy.logger.info(
                    "[FocusedSmoke] RELOAD_COMPLETED gun={} expectedMs={} actualMs={} deltaMs={}",
                    reloadGunId ?: currentGunId(player),
                    expectedReloadDurationMs,
                    reloadCompletedAtMs - reloadStartedAtMs,
                    reloadCompletedAtMs - reloadStartedAtMs - expectedReloadDurationMs,
                )
            }
            val actualMs = max(0L, reloadCompletedAtMs - reloadStartedAtMs)
            val deltaMs = actualMs - expectedReloadDurationMs
            if (FocusedSmokeRuntime.realAmmoEnabled) {
                val heldAfter = player.heldItemMainhand
                val ammoAfter = (heldAfter.item as? IGun)?.getCurrentAmmoCount(heldAfter) ?: -1
                val inventoryAfter = countInventoryAmmo(player, heldAfter)
                val loaded = ammoAfter - reloadStartAmmo
                val consumed = reloadStartInventoryAmmo - inventoryAfter
                // 背包弹药由服务端扣除，再经背包同步到达客户端，可能晚于本地换弹状态结束；最多等待 1 秒
                if ((loaded <= 0 || consumed < loaded) && System.currentTimeMillis() - reloadCompletedAtMs < 1_000L) {
                    return
                }
                TACZLegacy.logger.info(
                    "[FocusedSmoke] REAL_AMMO_RELOAD magazine={}->{} inventory={}->{}",
                    reloadStartAmmo, ammoAfter, reloadStartInventoryAmmo, inventoryAfter,
                )
                // 装入弹匣的子弹必须来自背包（枪膛的一发也计入消耗）
                if (loaded <= 0 || consumed < loaded) {
                    FocusedSmokeRuntime.markFailure("real_ammo_reload_mismatch_loaded${loaded}_consumed${consumed}")
                    step = Step.FAILED
                    return
                }
            }
            if (reloadTimingScripted) {
                val ammoAfter = (player.heldItemMainhand.item as? IGun)?.getCurrentAmmoCount(player.heldItemMainhand) ?: -1
                if (ammoAfter <= reloadStartAmmo) {
                    FocusedSmokeRuntime.markFailure("scripted_reload_no_ammo_added")
                    step = Step.FAILED
                    return
                }
                transition(Step.ATTEMPT_REGULAR_SHOT, "RELOAD_TIMING_SKIPPED reason=scripted ammo=${reloadStartAmmo}->${ammoAfter} actualMs=$actualMs")
                return
            }
            if (abs(deltaMs) > RELOAD_TOLERANCE_MS) {
                FocusedSmokeRuntime.markFailure("reload_timing_delta_${deltaMs}")
                step = Step.FAILED
                return
            }
            if (java.lang.Boolean.getBoolean("tacz.focusedSmoke.unloadTest") && unloadTestPhase == 0) {
                // 换弹完成后先做卸弹测试，测试结束后重新换弹再继续后面的步骤
                TACZLegacy.logger.info("[FocusedSmoke] RELOAD_TIMING_OK deltaMs={}", deltaMs)
                unloadTestPhase = 1
                unloadTestStartMs = System.currentTimeMillis()
                return
            }
            transition(Step.ATTEMPT_REGULAR_SHOT, "RELOAD_TIMING_OK deltaMs=$deltaMs")
            return
        }
        // 脚本驱动的逐发装填（霰弹枪空仓换弹等）总时长与装填数量相关，给更宽的上限
        val timeoutPaddingMs = if (reloadTimingScripted) SCRIPTED_RELOAD_TIMEOUT_MS else RELOAD_TIMEOUT_PADDING_MS
        if (elapsedMs() > expectedReloadDurationMs + timeoutPaddingMs) {
            FocusedSmokeRuntime.markFailure("reload_timeout")
            step = Step.FAILED
        }
    }

    private fun handleAttemptRegularShot(player: EntityPlayerSP) {
        val plan = FocusedSmokeRuntime.currentPlan() ?: run {
            FocusedSmokeRuntime.markFailure("no_regular_gun_plan")
            step = Step.FAILED
            return
        }
        if (FocusedSmokeRuntime.duplicateGunEnabled) {
            // 回归场景：切换到另一把完全相同的枪再开火
            switchHotbarSlot(player, FocusedSmokeRuntime.DUPLICATE_GUN_SLOT)
        } else {
            ensureHoldingGun(player, plan.regularGunId, preferredSlot = 0)
        }
        val operator = IGunOperator.fromLivingEntity(player)
        if (!holdsGun(player, plan.regularGunId) || !canAttemptShoot(operator)) {
            if (elapsedMs() > REGULAR_PROJECTILE_WAIT_MS) {
                FocusedSmokeRuntime.markFailure("regular_shot_not_ready")
                step = Step.FAILED
            }
            return
        }
        applyRegularShotViewOverride(player)
        if (System.currentTimeMillis() - lastShootAttemptAtMs < SHOOT_RETRY_INTERVAL_MS) {
            return
        }
        player.isSprinting = false
        lastShootAttemptAtMs = System.currentTimeMillis()
        val result = attemptSmokeShoot(
            player,
            operator,
            pitch = FocusedSmokeRuntime.regularShotPitchOverride ?: player.rotationPitch,
            yaw = FocusedSmokeRuntime.regularShotYawOverride ?: player.rotationYaw,
        )
        FocusedSmokeRuntime.markRegularShootResult(result.name, plan.regularGunId)
        if (result == ShootResult.SUCCESS) {
            transition(Step.WAIT_REGULAR_PROJECTILE, "REGULAR_SHOT_SENT gun=${plan.regularGunId}")
        } else if (elapsedMs() > REGULAR_PROJECTILE_WAIT_MS) {
            FocusedSmokeRuntime.markFailure("regular_shot_failed_${result.name.lowercase()}")
            step = Step.FAILED
        }
    }

    private fun applyRegularShotViewOverride(player: EntityPlayerSP) {
        val pitchOverride = FocusedSmokeRuntime.regularShotPitchOverride
        val yawOverride = FocusedSmokeRuntime.regularShotYawOverride
        if (pitchOverride == null && yawOverride == null) {
            return
        }
        pitchOverride?.let { pitch ->
            player.prevRotationPitch = pitch
            player.rotationPitch = pitch
            player.prevRenderArmPitch = pitch
            player.renderArmPitch = pitch
        }
        yawOverride?.let { yaw ->
            player.prevRotationYaw = yaw
            player.rotationYaw = yaw
            player.prevRotationYawHead = yaw
            player.rotationYawHead = yaw
            player.prevRenderArmYaw = yaw
            player.renderArmYaw = yaw
        }
    }

    private fun handleWaitRegularProjectile() {
        val plan = FocusedSmokeRuntime.currentPlan() ?: run {
            FocusedSmokeRuntime.markFailure("no_regular_gun_plan")
            step = Step.FAILED
            return
        }
        if (FocusedSmokeRuntime.regularProjectileObserved &&
            FocusedSmokeRuntime.hasObservedExpectedRegularFireCount() &&
            FocusedSmokeRuntime.hitTargetSatisfied()
        ) {
            if (FocusedSmokeRuntime.craftEnabled && craftState == 0) {
                craftState = 1
                transition(Step.CRAFT_OPEN, "CRAFT_BEGIN pos=${FocusedSmokeRuntime.craftTablePos}")
                return
            }
            if (FocusedSmokeRuntime.ghostShotStressEnabled && ghostStressTick < 0) {
                ghostStressTick = 0
                transition(Step.GHOST_SHOT_STRESS, "GHOST_STRESS_BEGIN cycles=$GHOST_STRESS_CYCLES")
                return
            }
            if (FocusedSmokeRuntime.rpmTestEnabled && rpmTestStartMs == 0L) {
                rpmTestStartMs = -1L
                transition(Step.RPM_TEST, "RPM_TEST_ENTER")
                return
            }
            if (plan.explosiveGunId == null) {
                finalizeRun()
            } else {
                transition(
                    Step.SWITCH_EXPLOSIVE,
                    "REGULAR_PROJECTILE_GATE_OPEN gun=${plan.regularGunId} fireCount=${FocusedSmokeRuntime.regularGunFireCount}/${FocusedSmokeRuntime.expectedRegularFireCount()}"
                )
            }
            return
        }
        if (elapsedMs() > REGULAR_PROJECTILE_WAIT_MS) {
            val reason = if (!FocusedSmokeRuntime.regularProjectileObserved) {
                "regular_projectile_missing"
            } else {
                "regular_burst_incomplete_${FocusedSmokeRuntime.regularGunFireCount}_of_${FocusedSmokeRuntime.expectedRegularFireCount()}"
            }
            FocusedSmokeRuntime.markFailure(reason)
            step = Step.FAILED
        }
    }

    /**
     * Ghost shot 压力测试：复现真实输入路径的时序（停止疾跑并发包后立即尝试开火、切到同款枪后立即开火），
     * 客户端只有在本地判定成功时才会发送射击包，因此服务端任何非 SUCCESS 的结果都意味着
     * “客户端播放了开火动画，但服务端没有发射子弹”。
     */
    private fun countMatching(player: EntityPlayerSP, template: net.minecraft.item.ItemStack): Int {
        var total = 0
        for (slot in 0 until player.inventory.sizeInventory) {
            val stack = player.inventory.getStackInSlot(slot)
            if (net.minecraft.item.ItemStack.areItemsEqual(stack, template) && net.minecraft.item.ItemStack.areItemStackTagsEqual(stack, template)) {
                total += stack.count
            }
        }
        return total
    }

    private var craftStage = 0

    /**
     * 截图用：tacz.focusedSmoke.craftPreviewRecipe 可用分号列出多个阶段，每 4 秒切换一个。
     * 阶段是配方 ID（切到该配方查看预览）或 filter（展开筛选列表）。
     */
    private fun advanceCraftStages(screen: com.tacz.legacy.client.gui.GunSmithTableScreen) {
        val stages = System.getProperty("tacz.focusedSmoke.craftPreviewRecipe").orEmpty().split(';').filter(String::isNotBlank)
        val stage = stages.getOrNull(craftStage) ?: return
        if (System.currentTimeMillis() - craftGuiOpenedAtMs < (craftStage + 1) * 4000L) {
            return
        }
        craftStage++
        val done = if (stage == "filter") {
            screen.openFilterPanelForTest()
            true
        } else {
            screen.selectRecipe(net.minecraft.util.ResourceLocation(stage))
        }
        TACZLegacy.logger.info("[FocusedSmoke] CRAFT_STAGE_{} stage={} done={}", craftStage, stage, done)
    }

    private fun handleCraftOpen(player: EntityPlayerSP) {
        val mc = Minecraft.getMinecraft()
        val pos = FocusedSmokeRuntime.craftTablePos
        val recipe = FocusedSmokeRuntime.craftRecipe
        if (pos == null || recipe == null) {
            FocusedSmokeRuntime.markFailure("craft_not_prepared")
            step = Step.FAILED
            return
        }
        val container = player.openContainer as? com.tacz.legacy.common.inventory.GunSmithTableContainer
        if (container != null && mc.currentScreen is com.tacz.legacy.client.gui.GunSmithTableScreen) {
            // 截图用：可通过 tacz.focusedSmoke.craftHoldMs 让工作台界面保持打开一段时间
            val holdMs = System.getProperty("tacz.focusedSmoke.craftHoldMs")?.toLongOrNull() ?: 0L
            if (craftGuiOpenedAtMs == 0L) {
                craftGuiOpenedAtMs = System.currentTimeMillis()
                TACZLegacy.logger.info("[FocusedSmoke] CRAFT_GUI_OPEN holdMs={}", holdMs)
            }
            advanceCraftStages(mc.currentScreen as com.tacz.legacy.client.gui.GunSmithTableScreen)
            if (System.currentTimeMillis() - craftGuiOpenedAtMs < holdMs) {
                return
            }
            craftResultBefore = countMatching(player, recipe.result)
            craftMaterialBefore = recipe.materials.first().ingredient.getMatchingStacks().first().let { countMatching(player, it) }
            TACZNetworkHandler.sendToServer(com.tacz.legacy.common.network.message.client.ClientMessageGunSmithCraft(container.windowId, recipe.id))
            transition(Step.CRAFT_WAIT, "CRAFT_REQUEST_SENT recipe=${recipe.id} window=${container.windowId} blockId=${container.blockId}")
            return
        }
        if (keepAliveGuiActive || mc.currentScreen is GuiChat) {
            mc.displayGuiScreen(null)
            keepAliveGuiActive = false
        }
        // 截图用：俯视模式下先停留几秒再打开工作台界面
        if ((java.lang.Boolean.getBoolean("tacz.focusedSmoke.topDownView") || java.lang.Boolean.getBoolean("tacz.focusedSmoke.frontView")) && elapsedMs() < 5_000L) {
            return
        }
        if (System.currentTimeMillis() - lastShootAttemptAtMs >= 1000L) {
            lastShootAttemptAtMs = System.currentTimeMillis()
            val hit = net.minecraft.util.math.Vec3d(pos.x + 0.5, pos.y + 1.0, pos.z + 0.5)
            val result = mc.playerController.processRightClickBlock(player, mc.world, pos, net.minecraft.util.EnumFacing.UP, hit, net.minecraft.util.EnumHand.MAIN_HAND)
            TACZLegacy.logger.info("[FocusedSmoke] CRAFT_RIGHT_CLICK result={}", result)
        }
        if (elapsedMs() > 10_000L) {
            FocusedSmokeRuntime.markFailure("craft_gui_not_opened")
            step = Step.FAILED
        }
    }

    private fun handleCraftWait(player: EntityPlayerSP) {
        val recipe = FocusedSmokeRuntime.craftRecipe ?: return
        val resultNow = countMatching(player, recipe.result)
        val materialNow = recipe.materials.first().ingredient.getMatchingStacks().first().let { countMatching(player, it) }
        if (resultNow > craftResultBefore) {
            TACZLegacy.logger.info(
                "[FocusedSmoke] CRAFT_COMPLETED result={}->{} firstMaterial={}->{}",
                craftResultBefore, resultNow, craftMaterialBefore, materialNow,
            )
            if (!player.capabilities.isCreativeMode && materialNow >= craftMaterialBefore) {
                FocusedSmokeRuntime.markFailure("craft_material_not_consumed")
                step = Step.FAILED
                return
            }
            player.closeScreen()
            craftState = 2
            FocusedSmokeRuntime.notifyCraftCompleted()
            transition(Step.WAIT_REGULAR_PROJECTILE, "CRAFT_DONE")
            return
        }
        if (elapsedMs() > 8_000L) {
            FocusedSmokeRuntime.markFailure("craft_result_missing")
            step = Step.FAILED
        }
    }

    private fun countInventoryAmmo(player: EntityPlayerSP, gun: net.minecraft.item.ItemStack): Int {
        var total = 0
        for (slot in 0 until player.inventory.sizeInventory) {
            val stack = player.inventory.getStackInSlot(slot)
            val ammo = stack.item as? com.tacz.legacy.api.item.IAmmo ?: continue
            if (ammo.isAmmoOfGun(gun, stack)) {
                total += stack.count
            }
        }
        return total
    }

    private var rpmTestStartMs: Long = 0L
    /** 每种射击结果的次数：没有打出子弹时用来看原因（NEED_BOLT、COOL_DOWN 等） */
    private val rpmTestResults = java.util.EnumMap<ShootResult, Int>(ShootResult::class.java)
    private val rpmTestDurationMs: Long = java.lang.Long.getLong("tacz.focusedSmoke.rpmTestMs", 1500L)

    /**
     * 射速测试：与 LegacyClientPlayerGunBridge.processShootInput 一样，按住开火键期间每 tick 请求一次射击。
     * 实际射击间隔看服务端 SERVER_SHOOT_RESULT 的 timestamp（客户端开火时刻，毫秒）。
     */
    private fun handleRpmTest(player: EntityPlayerSP) {
        val now = System.currentTimeMillis()
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun
        if (rpmTestStartMs < 0L) {
            rpmTestStartMs = now
            val gunData = iGun?.let { com.tacz.legacy.common.resource.GunDataAccessor.getGunData(it.getGunId(stack)) }
            val intervalMs = if (iGun != null && gunData != null) {
                com.tacz.legacy.common.resource.GunPropertyCache.shootIntervalMs(stack, iGun, iGun.getGunId(stack), gunData)
            } else {
                -1L
            }
            TACZLegacy.logger.info(
                "[FocusedSmoke] RPM_TEST_BEGIN gun={} fireMode={} expectedIntervalMs={} durationMs={} pitch={}",
                iGun?.getGunId(stack), iGun?.getFireMode(stack), intervalMs, rpmTestDurationMs, player.rotationPitch,
            )
        }
        if (now - rpmTestStartMs >= rpmTestDurationMs) {
            TACZLegacy.logger.info("[FocusedSmoke] RPM_TEST_DONE clientShots={} elapsedMs={} pitch={} results={}", rpmTestResults[ShootResult.SUCCESS] ?: 0, now - rpmTestStartMs, player.rotationPitch, rpmTestResults)
            rpmTestStartMs = Long.MAX_VALUE
            FocusedSmokeRuntime.notifyRpmTestCompleted()
            handleWaitRegularProjectile()
            return
        }
        if (iGun == null) {
            return
        }
        val result = LegacyClientShootCoordinator.attemptShoot(player, IGunOperator.fromLivingEntity(player))
        rpmTestResults.merge(result, 1, Int::plus)
    }

    private fun handleGhostShotStress(player: EntityPlayerSP) {
        val operator = IGunOperator.fromLivingEntity(player)
        val cycle = ghostStressTick / GHOST_STRESS_CYCLE_TICKS
        val phaseTick = ghostStressTick % GHOST_STRESS_CYCLE_TICKS
        if (cycle >= GHOST_STRESS_CYCLES) {
            KeyBinding.setKeyBindState(Minecraft.getMinecraft().gameSettings.keyBindForward.keyCode, false)
            player.isSprinting = false
            TACZLegacy.logger.info("[FocusedSmoke] GHOST_STRESS_DONE clientShots={}", ghostStressClientShots)
            ghostStressTick = Int.MAX_VALUE
            FocusedSmokeRuntime.notifyGhostStressCompleted()
            handleWaitRegularProjectile()
            return
        }
        ghostStressTick++
        val sprintCycle = cycle % 2 == 0
        val forwardKey = Minecraft.getMinecraft().gameSettings.keyBindForward
        if (sprintCycle) {
            // 前 10 tick 按住前进并疾跑（疾跑状态由原版 EntityPlayerSP 自动同步给服务端），
            // 之后松开前进并按住开火（与 LegacyClientPlayerGunBridge.processShootInput 相同的处理顺序）
            if (phaseTick < 10) {
                KeyBinding.setKeyBindState(forwardKey.keyCode, true)
                player.isSprinting = true
                return
            }
            if (phaseTick == 10) {
                KeyBinding.setKeyBindState(forwardKey.keyCode, false)
            }
        } else if (phaseTick == 0) {
            // 在两把同款枪之间切换后立即开火
            val target = if (player.inventory.currentItem == 0) FocusedSmokeRuntime.GHOST_STRESS_GUN_SLOT else 0
            switchHotbarSlot(player, target)
        }
        if (player.isSprinting) {
            player.isSprinting = false
            player.connection.sendPacket(CPacketEntityAction(player, CPacketEntityAction.Action.STOP_SPRINTING))
        }
        val result = LegacyClientShootCoordinator.attemptShoot(player, operator)
        if (result == ShootResult.SUCCESS) {
            ghostStressClientShots++
            TACZLegacy.logger.info("[FocusedSmoke] GHOST_STRESS_CLIENT_SHOT cycle={} phaseTick={} sprintCycle={}", cycle, phaseTick, sprintCycle)
        }
    }

    private fun handleSwitchExplosive(player: EntityPlayerSP) {
        val plan = FocusedSmokeRuntime.currentPlan() ?: run {
            FocusedSmokeRuntime.markFailure("no_regular_gun_plan")
            step = Step.FAILED
            return
        }
        val explosiveGunId = plan.explosiveGunId ?: run {
            finalizeRun()
            return
        }
        ensureHoldingGun(player, explosiveGunId, preferredSlot = 1)
        if (!holdsGun(player, explosiveGunId)) {
            if (elapsedMs() > GEAR_TIMEOUT_MS) {
                FocusedSmokeRuntime.markFailure("explosive_gun_not_prepared")
                step = Step.FAILED
            }
            return
        }
        if (elapsedMs() >= BASELINE_DELAY_MS) {
            transition(Step.ATTEMPT_EXPLOSIVE_SHOT, "EXPLOSIVE_GUN_READY gun=$explosiveGunId")
        }
    }

    private fun handleAttemptExplosiveShot(player: EntityPlayerSP) {
        val plan = FocusedSmokeRuntime.currentPlan() ?: run {
            FocusedSmokeRuntime.markFailure("no_regular_gun_plan")
            step = Step.FAILED
            return
        }
        val explosiveGunId = plan.explosiveGunId ?: run {
            finalizeRun()
            return
        }
        ensureHoldingGun(player, explosiveGunId, preferredSlot = 1)
        val operator = IGunOperator.fromLivingEntity(player)
        if (!holdsGun(player, explosiveGunId) || !canAttemptShoot(operator)) {
            if (elapsedMs() > EXPLOSION_WAIT_MS) {
                FocusedSmokeRuntime.markFailure("explosive_shot_not_ready")
                step = Step.FAILED
            }
            return
        }
        if (System.currentTimeMillis() - lastShootAttemptAtMs < SHOOT_RETRY_INTERVAL_MS) {
            return
        }
        player.isSprinting = false
        lastShootAttemptAtMs = System.currentTimeMillis()
        val result = attemptSmokeShoot(player, operator, pitch = EXPLOSIVE_SHOT_PITCH)
        FocusedSmokeRuntime.markExplosiveShootResult(result.name, explosiveGunId)
        if (result == ShootResult.SUCCESS) {
            transition(Step.WAIT_EXPLOSION, "EXPLOSIVE_SHOT_SENT gun=$explosiveGunId")
        } else if (elapsedMs() > EXPLOSION_WAIT_MS) {
            FocusedSmokeRuntime.markFailure("explosive_shot_failed_${result.name.lowercase()}")
            step = Step.FAILED
        }
    }

    private fun handleWaitExplosion() {
        if (FocusedSmokeRuntime.explosionObserved) {
            finalizeRun()
            return
        }
        if (elapsedMs() > EXPLOSION_WAIT_MS) {
            FocusedSmokeRuntime.markFailure("explosion_missing")
            step = Step.FAILED
        }
    }

    private var finalizeHoldStartMs: Long = -1L

    private fun finalizeRun() {
        // 截图用：延长了枪口火焰显示时间时，结束前先停留同样长的时间，给外部截图留出窗口
        val holdMs = CaptureOverrides.MUZZLE_FLASH_HOLD_MS
        if (holdMs > 50L) {
            val now = System.currentTimeMillis()
            if (finalizeHoldStartMs < 0L) {
                finalizeHoldStartMs = now
            }
            if (now - finalizeHoldStartMs < holdMs) {
                return
            }
        }
        clearKeepAliveGuiIfNeeded(Minecraft.getMinecraft())
        if (FocusedSmokeRuntime.hasPassed()) {
            step = Step.COMPLETE
            return
        }
        val plan = FocusedSmokeRuntime.currentPlan()
        // 第三人称下不会渲染第一人称枪械动画
        val animationReady = FocusedSmokeRuntime.animationObserved || Minecraft.getMinecraft().gameSettings.thirdPersonView != 0
        val projectileReady = FocusedSmokeRuntime.regularProjectileObserved
        val explosionReady = plan?.explosiveGunId == null || FocusedSmokeRuntime.explosionObserved
        val hitReady = FocusedSmokeRuntime.hitTargetSatisfied()
        if (animationReady && projectileReady && explosionReady && hitReady) {
            step = Step.COMPLETE
            return
        }
        val reason = when {
            !animationReady -> "animation_missing"
            !projectileReady -> "regular_projectile_missing"
            !explosionReady -> "explosion_missing"
            !hitReady -> "hit_target_not_damaged"
            else -> "focused_smoke_incomplete"
        }
        FocusedSmokeRuntime.markFailure(reason)
        step = Step.FAILED
    }

    private fun canAttemptShoot(operator: IGunOperator): Boolean {
        if (operator.getSynDrawCoolDown() != 0L) {
            return false
        }
        if (operator.getSynReloadState().stateType.isReloading()) {
            return false
        }
        if (operator.getSynIsBolting()) {
            return false
        }
        return true
    }

    private fun canAttemptAim(operator: IGunOperator): Boolean {
        if (operator.getSynDrawCoolDown() != 0L) {
            return false
        }
        if (operator.getSynReloadState().stateType.isReloading()) {
            return false
        }
        if (operator.getSynIsBolting()) {
            return false
        }
        return true
    }

    private fun attemptSmokeShoot(
        player: EntityPlayerSP,
        operator: IGunOperator,
        pitch: Float = player.rotationPitch,
        yaw: Float = player.rotationYaw,
    ): ShootResult {
        // 有蓄力配置的开火模式（如 1.2.0 的左轮）要先蓄力：相当于一直按住扳机直到允许开火
        var charged = false
        for (i in 0 until 40) {
            if (LegacyClientShootCoordinator.chargeShoot(player, operator, true)) {
                charged = true
                break
            }
        }
        if (!charged) {
            return ShootResult.COOL_DOWN
        }
        if (LegacyClientShootCoordinator.chargeProgress > 0f) {
            TACZLegacy.logger.info("[FocusedSmoke] CHARGE_READY progress={}", LegacyClientShootCoordinator.chargeProgress)
        }
        return LegacyClientShootCoordinator.attemptShoot(player, operator, pitch, yaw, triggerAnimation = true)
    }

    private fun ensureHoldingGun(player: EntityPlayerSP, gunId: net.minecraft.util.ResourceLocation, preferredSlot: Int) {
        if (holdsGun(player, gunId)) {
            return
        }
        if (preferredSlot in 0..8 && stackGunId(player.inventory.getStackInSlot(preferredSlot)) == gunId) {
            switchHotbarSlot(player, preferredSlot)
            return
        }
        for (slot in 0..8) {
            if (stackGunId(player.inventory.getStackInSlot(slot)) == gunId) {
                switchHotbarSlot(player, slot)
                return
            }
        }
    }

    private fun switchHotbarSlot(player: EntityPlayerSP, slot: Int) {
        if (slot !in 0..8 || player.inventory.currentItem == slot) {
            return
        }
        player.inventory.currentItem = slot
        player.connection.sendPacket(CPacketHeldItemChange(slot))
    }

    private fun holdsGun(player: EntityPlayerSP, gunId: net.minecraft.util.ResourceLocation): Boolean =
        stackGunId(player.heldItemMainhand) == gunId

    private fun currentGunId(player: EntityPlayerSP): net.minecraft.util.ResourceLocation? = stackGunId(player.heldItemMainhand)

    private fun stackGunId(stack: net.minecraft.item.ItemStack): net.minecraft.util.ResourceLocation? =
        (stack.item as? IGun)?.getGunId(stack)

    private fun transition(next: Step, marker: String) {
        FocusedSmokeRuntime.setForcedAimActive(shouldKeepAutoAim(next))
        step = next
        stepEnteredAtMs = System.currentTimeMillis()
        lastShootAttemptAtMs = 0L
        com.tacz.legacy.TACZLegacy.logger.info("[FocusedSmoke] {}", marker)
    }

    private fun elapsedMs(): Long = max(0L, System.currentTimeMillis() - stepEnteredAtMs)

    private fun resetClientState() {
        step = Step.WAIT_MENU
        stepEnteredAtMs = System.currentTimeMillis()
        worldLaunchRequested = false
        worldReadyAtMs = 0L
        animationTimeoutLogged = false
        lastShootAttemptAtMs = 0L
        originalPauseOnLostFocus = null
        keepAliveGuiActive = false
        syntheticServerSoundDispatched = false
        syntheticServerSoundSkipped = false
        refitFocusTriggered = false
        refitPropertiesToggleTriggered = false
        refitInstallTriggered = false
        refitInstallVerified = false
        refitLaserPreviewTriggered = false
        refitExpectedAttachmentId = null
        reloadStartedAtMs = 0L
        expectedReloadDurationMs = 0L
        reloadGunId = null
        FocusedSmokeRuntime.setForcedAimActive(false)
    }

    private fun maintainClientLiveness(mc: Minecraft) {
        ensurePauseOnLostFocusDisabled(mc)
        updateKeepAliveGui(mc)
    }

    private fun ensurePauseOnLostFocusDisabled(mc: Minecraft) {
        if (originalPauseOnLostFocus == null) {
            originalPauseOnLostFocus = mc.gameSettings.pauseOnLostFocus
        }
        if (mc.gameSettings.pauseOnLostFocus) {
            mc.gameSettings.pauseOnLostFocus = false
            com.tacz.legacy.TACZLegacy.logger.info("[FocusedSmoke] pauseOnLostFocus=false")
        }
    }

    private fun restorePauseOnLostFocus(mc: Minecraft) {
        clearKeepAliveGuiIfNeeded(mc)
        val original = originalPauseOnLostFocus ?: return
        mc.gameSettings.pauseOnLostFocus = original
        originalPauseOnLostFocus = null
    }

    private fun updateKeepAliveGui(mc: Minecraft) {
        val wantsKeepAliveGui = when (step) {
            Step.WAIT_GEAR,
            Step.WAIT_BASELINE,
            Step.WAIT_FIRST_RENDER,
            Step.ATTEMPT_LEFT_CLICK_SUPPRESSION,
            Step.ATTEMPT_REFIT,
            Step.WAIT_REFIT,
            Step.ATTEMPT_INSPECT,
            Step.WAIT_INSPECT,
            Step.ATTEMPT_RELOAD,
            Step.WAIT_RELOAD,
            Step.ATTEMPT_REGULAR_SHOT,
            Step.WAIT_REGULAR_PROJECTILE,
            Step.SWITCH_EXPLOSIVE,
            Step.ATTEMPT_EXPLOSIVE_SHOT,
            Step.WAIT_EXPLOSION -> true
            else -> false
        }
        val isFocusAtRisk = !Display.isActive() || !mc.inGameHasFocus
        val shouldOpenChat = wantsKeepAliveGui && isFocusAtRisk
        if (shouldOpenChat) {
            if (mc.currentScreen == null) {
                mc.displayGuiScreen(GuiChat(""))
                keepAliveGuiActive = true
                com.tacz.legacy.TACZLegacy.logger.info(
                    "[FocusedSmoke] KEEPALIVE_GUI_OPEN screen=GuiChat displayActive={} inGameHasFocus={}",
                    Display.isActive(),
                    mc.inGameHasFocus,
                )
            }
            return
        }
        if (keepAliveGuiActive && (mc.currentScreen is GuiChat) && (!wantsKeepAliveGui || !isFocusAtRisk)) {
            clearKeepAliveGuiIfNeeded(mc)
        }
    }

    private fun nextPostAnimationStep(): Step = Step.ATTEMPT_LEFT_CLICK_SUPPRESSION

    private fun nextPostSuppressionStep(): Step = when {
        FocusedSmokeRuntime.refitPreviewEnabled -> Step.ATTEMPT_REFIT
        FocusedSmokeRuntime.autoAimEnabled -> Step.ATTEMPT_ADS
        FocusedSmokeRuntime.skipInspectEnabled -> nextPostInspectStep()
        else -> Step.ATTEMPT_INSPECT
    }

    private fun nextPostRefitStep(): Step =
        when {
            FocusedSmokeRuntime.autoAimEnabled -> Step.ATTEMPT_ADS
            FocusedSmokeRuntime.skipInspectEnabled -> nextPostInspectStep()
            else -> Step.ATTEMPT_INSPECT
        }

    private fun nextPostAimStep(): Step =
        if (FocusedSmokeRuntime.skipInspectEnabled) nextPostInspectStep() else Step.ATTEMPT_INSPECT

    private fun nextPostInspectStep(): Step =
        if (FocusedSmokeRuntime.skipReloadEnabled) Step.ATTEMPT_REGULAR_SHOT else Step.ATTEMPT_RELOAD

    private fun shouldKeepAutoAim(step: Step): Boolean {
        if (!FocusedSmokeRuntime.autoAimEnabled) {
            return false
        }
        return when (step) {
            Step.ATTEMPT_ADS,
            Step.WAIT_ADS,
            Step.ATTEMPT_REGULAR_SHOT,
            Step.WAIT_REGULAR_PROJECTILE -> true
            // 截图用：通过后保持开镜
            Step.COMPLETE -> java.lang.Boolean.getBoolean("tacz.focusedSmoke.holdAimAfterPass")
            else -> false
        }
    }

    private fun setAimState(operator: IGunOperator, aiming: Boolean) {
        if (operator.getSynIsAiming() == aiming) {
            return
        }
        operator.aim(aiming)
        TACZNetworkHandler.sendToServer(ClientMessagePlayerAim(aiming))
    }

    private fun findLeftClickProbeBlock(player: EntityPlayerSP): BlockPos? {
        val directHit = Minecraft.getMinecraft().objectMouseOver
        if (directHit?.typeOfHit == RayTraceResult.Type.BLOCK && directHit.blockPos != null && !player.world.isAirBlock(directHit.blockPos)) {
            return directHit.blockPos
        }

        val base = BlockPos(player.posX, player.posY, player.posZ)
        val candidates = mutableListOf<BlockPos>()
        for (radius in 0..4) {
            for (dy in -3..1) {
                for (dx in -radius..radius) {
                    for (dz in -radius..radius) {
                        if (radius > 0 && kotlin.math.abs(dx) != radius && kotlin.math.abs(dz) != radius) {
                            continue
                        }
                        candidates += base.add(dx, dy, dz)
                    }
                }
            }
        }
        return candidates.firstOrNull { !player.world.isAirBlock(it) } ?: base.north(2)
    }

    private fun clearKeepAliveGuiIfNeeded(mc: Minecraft) {
        if (!keepAliveGuiActive) {
            return
        }
        if (mc.currentScreen is GuiChat) {
            mc.displayGuiScreen(null)
            com.tacz.legacy.TACZLegacy.logger.info("[FocusedSmoke] KEEPALIVE_GUI_CLOSE")
        }
        keepAliveGuiActive = false
    }

    private fun maybeDispatchSyntheticServerSound(
        player: EntityPlayerSP,
        gunId: net.minecraft.util.ResourceLocation,
        displayId: net.minecraft.util.ResourceLocation?,
        soundKeys: List<String>,
    ) {
        if (syntheticServerSoundDispatched || syntheticServerSoundSkipped) {
            return
        }
        val actualDisplayId = displayId ?: return
        val soundKey = pickSyntheticServerSoundKey(soundKeys) ?: return
        val messageContext = createSyntheticClientMessageContext()
        if (messageContext == null) {
            syntheticServerSoundSkipped = true
            TACZLegacy.logger.info("[FocusedSmoke][Audio] SERVER_MESSAGE_SYNTHETIC_SKIPPED reason=context_unavailable")
            return
        }
        syntheticServerSoundDispatched = true
        ServerMessageSound.Handler().onMessage(
            ServerMessageSound(
                player.entityId,
                gunId,
                actualDisplayId,
                soundKey,
                0.15f,
                1.0f,
                8,
            ),
            messageContext,
        )
        TACZLegacy.logger.info(
            "[FocusedSmoke][Audio] SERVER_MESSAGE_SYNTHETIC_SENT gun={} display={} soundKey={}",
            gunId,
            actualDisplayId,
            soundKey,
        )
    }

    private fun pickSyntheticServerSoundKey(soundKeys: List<String>): String? {
        if (soundKeys.isEmpty()) {
            return null
        }
        return soundKeys.firstOrNull { it == "shoot" }
            ?: soundKeys.firstOrNull { it == "draw" }
            ?: soundKeys.firstOrNull { it == "reload_tactical" }
            ?: soundKeys.firstOrNull()
    }

    private fun createSyntheticClientMessageContext(): MessageContext? = runCatching {
        val constructor = MessageContext::class.java.getDeclaredConstructor(INetHandler::class.java, Side::class.java)
        constructor.isAccessible = true
        constructor.newInstance(null, Side.CLIENT)
    }.getOrNull()

    private fun reflectStateNames(stateMachine: AnimationStateMachine<*>?): String {
        if (stateMachine == null) {
            return "none"
        }
        return runCatching {
            val field = AnimationStateMachine::class.java.getDeclaredField("currentStates")
            field.isAccessible = true
            val states = field.get(stateMachine) as? Iterable<*>
            (states?.toList() ?: emptyList())
                .mapNotNull { state -> state?.javaClass?.simpleName?.takeIf(String::isNotBlank) ?: state?.javaClass?.name }
                .joinToString("|")
                .ifBlank { "empty" }
        }.getOrElse { error -> "error:${error.javaClass.simpleName}" }
    }

    private fun reflectRunnerSummary(controller: AnimationController?): String {
        if (controller == null) {
            return "none"
        }
        return runCatching {
            val field = AnimationController::class.java.getDeclaredField("currentRunners")
            field.isAccessible = true
            val runners = field.get(controller) as? List<*>
            (runners ?: emptyList<Any?>()).mapIndexedNotNull { index, value ->
                val runner = value as? ObjectAnimationRunner ?: return@mapIndexedNotNull null
                val status = when {
                    runner.isTransitioning -> "transition"
                    runner.isRunning -> "running"
                    runner.isHolding -> "holding"
                    runner.isStopped -> "stopped"
                    runner.isPausing -> "paused"
                    else -> "idle"
                }
                "#$index:${runner.animation.name}:$status"
            }.joinToString("|").ifBlank { "empty" }
        }.getOrElse { error -> "error:${error.javaClass.simpleName}" }
    }

    private fun collectAttachmentSummary(iGun: IGun, stack: net.minecraft.item.ItemStack): String {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val installed = AttachmentType.values()
            .asSequence()
            .filter { it != AttachmentType.NONE }
            .flatMap { type ->
                sequence {
                    val attachmentId = iGun.getAttachmentId(stack, type)
                    if (attachmentId != DefaultAssets.EMPTY_ATTACHMENT_ID) {
                        yield(formatAttachmentEntry(snapshot, type.toString(), attachmentId))
                    }
                    val builtIn = iGun.getBuiltInAttachmentId(stack, type)
                    if (builtIn != DefaultAssets.EMPTY_ATTACHMENT_ID) {
                        yield(formatAttachmentEntry(snapshot, "builtin-$type", builtIn))
                    }
                }
            }
            .toList()
        return installed.joinToString(",").ifBlank { "none" }
    }

    private fun formatAttachmentEntry(
        snapshot: com.tacz.legacy.common.resource.TACZRuntimeSnapshot,
        label: String,
        attachmentId: net.minecraft.util.ResourceLocation,
    ): String {
        val displayId = TACZGunPackPresentation.resolveAttachmentDisplayId(snapshot, attachmentId)
        val index = TACZClientAssetManager.getAttachmentIndex(attachmentId)
        val adapter = index?.adapterNodeName ?: "none"
        val showMuzzle = index?.isShowMuzzle ?: false
        val views = index?.views?.joinToString("|") ?: "none"
        return "$label=$attachmentId(display=${displayId ?: "none"};adapter=$adapter;showMuzzle=$showMuzzle;scope=${index?.isScope ?: false};sight=${index?.isSight ?: false};views=$views)"
    }

    private fun collectAimingPathSummary(model: Any?, stack: net.minecraft.item.ItemStack): String {
        val gunModel = model as? BedrockGunModel ?: return "none"
        return gunModel.resolveAimingViewPath(stack)
            ?.joinToString(">") { part -> part.name ?: "<anon>" }
            ?.ifBlank { "empty" }
            ?: "none"
    }
}
