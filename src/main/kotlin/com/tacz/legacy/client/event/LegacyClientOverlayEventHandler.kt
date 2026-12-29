package com.tacz.legacy.client.event

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.client.foundation.TACZAsciiFontHelper
import com.tacz.legacy.client.gameplay.ClientAimingProgress
import com.tacz.legacy.client.gameplay.LegacyClientGunAnimationDriver
import com.tacz.legacy.client.gui.GunRefitScreen
import com.tacz.legacy.client.gui.GunSmithTableScreen
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
import com.tacz.legacy.client.input.LegacyKeyBindings
import com.tacz.legacy.client.renderer.crosshair.CrosshairType
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.pojo.display.gun.AmmoCountStyle
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.block.LegacyAmmoStorageBlock
import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import com.tacz.legacy.common.block.LegacyGunSmithTableBlock
import com.tacz.legacy.common.block.entity.GunDisplayCaseTileEntity
import com.tacz.legacy.common.config.GunPegboardItemConfigRead
import com.tacz.legacy.common.config.InteractKeyConfigRead
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.integration.shouldersurfing.ShoulderSurfingCompat
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import com.tacz.legacy.common.resource.GunDataAccessor
import java.text.DecimalFormat
import java.util.Locale
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.client.gui.Gui
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.entity.EntityList
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.MathHelper
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.text.translation.I18n
import net.minecraftforge.client.event.RenderGameOverlayEvent
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

internal object LegacyClientOverlayEventHandler {
    private val SEMI: ResourceLocation = ResourceLocation("tacz", "textures/hud/fire_mode_semi.png")
    private val AUTO: ResourceLocation = ResourceLocation("tacz", "textures/hud/fire_mode_auto.png")
    private val BURST: ResourceLocation = ResourceLocation("tacz", "textures/hud/fire_mode_burst.png")
    private val HEAT_BASE: ResourceLocation = ResourceLocation("tacz", "textures/hud/heat_base.png")
    private val HIT_ICON: ResourceLocation = ResourceLocation("tacz", "textures/crosshair/hit/hit_marker.png")

    private val currentAmmoFormat: DecimalFormat = DecimalFormat("000")
    private val currentAmmoFormatPercent: DecimalFormat = DecimalFormat("000%")
    private val reserveAmmoFormat: DecimalFormat = DecimalFormat("0000")
    private val heatPercentFormat: DecimalFormat = DecimalFormat("0.0%")
    private var heatScale: Float = 0.25f
    private var lastFocusedSmokeCrosshairKey: String? = null
    private var lastFocusedSmokeHudKey: String? = null

    /**
     * 打开枪械工作台、改装界面时不渲染任何 HUD（上游 PreventsHotbarEvent 会取消所有原版与模组覆盖层），
     * 否则快捷栏、生命值、弹药显示会叠在界面与枪械模型上。取消 ALL 后 ALL 的 Post 事件也不会触发。
     */
    @SubscribeEvent
    fun onRenderAll(event: RenderGameOverlayEvent.Pre) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) {
            return
        }
        val screen = Minecraft.getMinecraft().currentScreen
        if (screen is GunSmithTableScreen || screen is GunRefitScreen) {
            event.isCanceled = true
        }
    }

    @SubscribeEvent
    fun onRenderCrosshair(event: RenderGameOverlayEvent.Pre) {
        if (event.type != RenderGameOverlayEvent.ElementType.CROSSHAIRS) {
            return
        }
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: return
        if (player.isSpectator || !IGun.mainHandHoldGun(player)) {
            return
        }
        event.isCanceled = true
        renderHitMarker(mc)

        val gunStack = player.heldItemMainhand
        gunStack.item as? IGun ?: return
        val operator = IGunOperator.fromLivingEntity(player)
        if (operator.getSynReloadState().stateType != com.tacz.legacy.api.entity.ReloadState.StateType.NOT_RELOADING) {
            return
        }
        // 越肩视角：第三人称与瞄准时也显示准星（上游 ShoulderSurfingCompat.showCrosshair）
        val shoulderSurfing = ShoulderSurfingCompat.showCrosshair()
        if (mc.currentScreen is GunRefitScreen || (mc.gameSettings.thirdPersonView != 0 && !shoulderSurfing)) {
            return
        }

        val displayInstance = LegacyClientGunAnimationDriver.resolveDisplayInstance(gunStack)
        val shouldForceShow = displayInstance?.isShowCrosshair == true || shoulderSurfing
        if (ClientAimingProgress.get(player, event.partialTicks) > 0.9f && !shouldForceShow) {
            return
        }
        if (displayInstance?.animationStateMachine?.context?.shouldHideCrossHair() == true) {
            return
        }
        renderCrosshair(mc)
    }

    @SubscribeEvent
    fun onRenderOverlay(event: RenderGameOverlayEvent.Post): Unit {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) {
            return
        }
        renderGunHud(event)
        renderKillAmountOverlay(event)
        renderInteractPrompt(event)
    }

    private fun renderHitMarker(mc: Minecraft) {
        val scaled = ScaledResolution(mc)
        val snapshot = LegacyHitFeedbackState.currentHitMarkerSnapshot(
            now = GunTime.nowMillis(),
            startPosition = LegacyConfigManager.client.hitMarkerStartPosition.toFloat(),
        ) ?: return

        val x = scaled.scaledWidth / 2f - 8f
        val y = scaled.scaledHeight / 2f - 8f
        val red = 1f
        val green = if (snapshot.headShotTint) 0f else 1f
        val blue = if (snapshot.headShotTint) 0f else 1f

        GlStateManager.pushMatrix()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        GlStateManager.color(red, green, blue, snapshot.alpha)
        mc.textureManager.bindTexture(HIT_ICON)
        Gui.drawModalRectWithCustomSizedTexture((x - snapshot.offset).toInt(), (y - snapshot.offset).toInt(), 0f, 0f, 8, 8, 16f, 16f)
        Gui.drawModalRectWithCustomSizedTexture((x + 8f + snapshot.offset).toInt(), (y - snapshot.offset).toInt(), 8f, 0f, 8, 8, 16f, 16f)
        Gui.drawModalRectWithCustomSizedTexture((x - snapshot.offset).toInt(), (y + 8f + snapshot.offset).toInt(), 0f, 8f, 8, 8, 16f, 16f)
        Gui.drawModalRectWithCustomSizedTexture((x + 8f + snapshot.offset).toInt(), (y + 8f + snapshot.offset).toInt(), 8f, 8f, 8, 8, 16f, 16f)
        GlStateManager.color(1f, 1f, 1f, 1f)
        GlStateManager.disableBlend()
        GlStateManager.popMatrix()
    }

    private fun renderGunHud(event: RenderGameOverlayEvent.Post): Unit {
        val mc = Minecraft.getMinecraft()
        if (!shouldRenderPersistentGunHud(mc)) {
            return
        }
        val player = mc.player ?: return
        if (player.isSpectator || !IGun.mainHandHoldGun(player)) {
            return
        }
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: return
        val gunId = iGun.getGunId(stack)
        val gunData = GunDataAccessor.getGunData(gunId) ?: return

        val heatInfo = LegacyRuntimeTooltipSupport.resolveHeatInfo(stack, gunId, iGun)
        val overheatLocked = heatInfo?.locked == true
        val useInventoryAmmo = iGun.useInventoryAmmo(stack)
        val useDummyAmmo = iGun.useDummyAmmo(stack)
        val currentAmmo = if (useInventoryAmmo) {
            val reserve = LegacyRuntimeTooltipSupport.countInventoryAmmo(player, stack)
            reserve + if (iGun.hasBulletInBarrel(stack) && gunData.boltType != com.tacz.legacy.common.resource.BoltType.OPEN_BOLT) 1 else 0
        } else {
            LegacyRuntimeTooltipSupport.getCurrentAmmoWithBarrel(stack, iGun, gunData)
        }.coerceIn(0, 9999)
        // 上游用不含膛内子弹的弹匣容量判断变红与百分比
        val maxAmmo = LegacyGunRefitRuntime.computeAmmoCapacity(stack)
        val reserveAmmo = when {
            useInventoryAmmo -> 0
            gunData.isReloadInfinite -> Int.MAX_VALUE
            useDummyAmmo -> iGun.getDummyAmmoAmount(stack)
            else -> LegacyRuntimeTooltipSupport.countInventoryAmmo(player, stack)
        }.coerceIn(0, 9999)

        val ammoCountColor = when {
            overheatLocked || (currentAmmo < maxAmmo * 0.25f && currentAmmo < 10) -> 0xFF5555
            useInventoryAmmo && useDummyAmmo -> 0x55FFFF
            useInventoryAmmo -> 0xFFFF55
            else -> 0xFFFFFF
        }
        val reserveColor = if (!useInventoryAmmo && useDummyAmmo) 0x55FFFF else 0xAAAAAA

        // Resolve ammo count style from display JSON
        val displayId = LegacyRuntimeTooltipSupport.resolveGunDisplayId(stack, iGun)
        val gunDisplay = displayId?.let(TACZClientAssetManager::getGunDisplay)
        val ammoCountStyle = gunDisplay?.ammoCountStyle ?: AmmoCountStyle.NORMAL

        val currentAmmoText = if (ammoCountStyle == AmmoCountStyle.PERCENT) {
            currentAmmoFormatPercent.format(currentAmmo.toFloat() / if (maxAmmo == 0) 1f else maxAmmo.toFloat())
        } else {
            currentAmmoFormat.format(currentAmmo)
        }
        val reserveText = when {
            useInventoryAmmo -> ""
            gunData.isReloadInfinite -> "∞"
            else -> reserveAmmoFormat.format(reserveAmmo)
        }
        logFocusedSmokeHud(
            screenName = mc.currentScreen?.javaClass?.simpleName ?: "null",
            gunId = gunId,
            displayId = displayId,
            ammoCountStyle = ammoCountStyle,
            useInventoryAmmo = useInventoryAmmo,
            useDummyAmmo = useDummyAmmo,
            currentAmmo = currentAmmo,
            maxAmmo = maxAmmo,
            reserveAmmo = reserveAmmo,
            currentAmmoText = currentAmmoText,
            reserveText = reserveText,
        )

        val width = event.resolution.scaledWidth
        val height = event.resolution.scaledHeight
        val font = mc.fontRenderer

        Gui.drawRect(width - 75, height - 43, width - 74, height - 25, 0xFFFFFFFF.toInt())

        GlStateManager.pushMatrix()
        GlStateManager.scale(1.5f, 1.5f, 1f)
        TACZAsciiFontHelper.drawString(font, currentAmmoText, (width - 70) / 1.5f, (height - 43) / 1.5f, ammoCountColor, false)
        GlStateManager.popMatrix()

        GlStateManager.pushMatrix()
        GlStateManager.scale(0.8f, 0.8f, 1f)
        TACZAsciiFontHelper.drawString(
            font,
            reserveText,
            (width - 68 + TACZAsciiFontHelper.getStringWidth(font, currentAmmoText) * 1.5f) / 0.8f,
            (height - 43) / 0.8f,
            reserveColor,
            false,
        )
        GlStateManager.popMatrix()

        // 游戏与模组版本（上游 GunHudOverlay）
        GlStateManager.pushMatrix()
        GlStateManager.scale(0.5f, 0.5f, 1f)
        TACZAsciiFontHelper.drawStringWithShadow(
            font, "${MinecraftForge.MC_VERSION}-${TACZLegacy.VERSION}", (width - 70) / 0.5f, (height - 29f) / 0.5f, 0xAAAAAA,
        )
        GlStateManager.popMatrix()

        // Resolve HUD textures through the client asset runtime (same path slot
        // textures use), not by hand-crafting paths from raw display JSON.
        val hudPrimary = gunDisplay?.hudTextureLocation?.let(TACZClientAssetManager::getTextureLocation)
        val hudEmpty = gunDisplay?.hudEmptyTextureLocation?.let(TACZClientAssetManager::getTextureLocation)
        val hudTexture = when {
            currentAmmo <= 0 || overheatLocked -> hudEmpty ?: hudPrimary
            else -> hudPrimary
        }
        if (hudTexture != null) {
            GlStateManager.enableBlend()
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
            mc.textureManager.bindTexture(hudTexture)
            if ((currentAmmo <= 0 || overheatLocked) && hudEmpty == null) {
                GlStateManager.color(1f, 0.3f, 0.3f, 1f)
            } else {
                GlStateManager.color(1f, 1f, 1f, 1f)
            }
            Gui.drawModalRectWithCustomSizedTexture(width - 117, height - 44, 0f, 0f, 39, 13, 39f, 13f)
            GlStateManager.color(1f, 1f, 1f, 1f)
        }

        val fireModeTexture = when (iGun.getFireMode(stack)) {
            FireMode.AUTO -> AUTO
            FireMode.BURST -> BURST
            else -> SEMI
        }
        mc.textureManager.bindTexture(fireModeTexture)
        Gui.drawModalRectWithCustomSizedTexture(
            (width - 68.5 + TACZAsciiFontHelper.getStringWidth(font, currentAmmoText) * 1.5).toInt(),
            height - 38,
            0f,
            0f,
            10,
            10,
            10f,
            10f,
        )

        if (heatInfo != null) {
            renderHeatBar(mc, width, height, heatInfo.current / heatInfo.max, heatInfo.locked)
        }
    }

    private fun renderCrosshair(mc: Minecraft) {
        if (mc.gameSettings.hideGUI) {
            return
        }
        val type = CrosshairType.fromConfig(LegacyConfigManager.client.crosshairType)
        val texture = CrosshairType.getTextureLocation(type)
        val scaled = ScaledResolution(mc)
        val x = scaled.scaledWidth / 2 - 8
        val y = scaled.scaledHeight / 2 - 8
        GlStateManager.pushMatrix()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        GlStateManager.color(1f, 1f, 1f, 0.9f)
        mc.textureManager.bindTexture(texture)
        Gui.drawModalRectWithCustomSizedTexture(x, y, 0f, 0f, 16, 16, 16f, 16f)
        GlStateManager.color(1f, 1f, 1f, 1f)
        GlStateManager.disableBlend()
        GlStateManager.popMatrix()
        logFocusedSmokeCrosshair(type, texture)
    }

    private fun logFocusedSmokeCrosshair(type: CrosshairType, texture: ResourceLocation) {
        if (!System.getProperty("tacz.focusedSmoke", "false").toBoolean()) {
            return
        }
        val key = "${type.name}|$texture"
        if (lastFocusedSmokeCrosshairKey == key) {
            return
        }
        lastFocusedSmokeCrosshairKey = key
        TACZLegacy.logger.info("[FocusedSmoke] CROSSHAIR_RENDERED type={} texture={}", type.name.lowercase(Locale.ROOT), texture)
    }

    private fun logFocusedSmokeHud(
        screenName: String,
        gunId: ResourceLocation,
        displayId: ResourceLocation?,
        ammoCountStyle: AmmoCountStyle,
        useInventoryAmmo: Boolean,
        useDummyAmmo: Boolean,
        currentAmmo: Int,
        maxAmmo: Int,
        reserveAmmo: Int,
        currentAmmoText: String,
        reserveText: String,
    ) {
        if (!System.getProperty("tacz.focusedSmoke", "false").toBoolean()) {
            return
        }
        val key = listOf(
            screenName,
            gunId.toString(),
            displayId?.toString() ?: "null",
            ammoCountStyle.name,
            useInventoryAmmo.toString(),
            useDummyAmmo.toString(),
            currentAmmo.toString(),
            maxAmmo.toString(),
            reserveAmmo.toString(),
            currentAmmoText,
            reserveText,
        ).joinToString("|")
        if (lastFocusedSmokeHudKey == key) {
            return
        }
        lastFocusedSmokeHudKey = key
        TACZLegacy.logger.info(
            "[FocusedSmoke] HUD_AMMO screen={} gun={} display={} style={} useInventoryAmmo={} useDummyAmmo={} current={} max={} reserve={} currentText={} reserveText={}",
            screenName,
            gunId,
            displayId ?: "null",
            ammoCountStyle.name.lowercase(Locale.ROOT),
            useInventoryAmmo,
            useDummyAmmo,
            currentAmmo,
            maxAmmo,
            reserveAmmo,
            currentAmmoText,
            reserveText,
        )
    }

    private fun shouldRenderPersistentGunHud(mc: Minecraft): Boolean {
        if (!LegacyConfigManager.client.gunHudEnable || mc.gameSettings.hideGUI) {
            return false
        }
        return mc.player != null && mc.world != null
    }

    private fun renderHeatBar(mc: Minecraft, width: Int, height: Int, rawPercent: Float, locked: Boolean): Unit {
        val percent = rawPercent.coerceIn(0f, 1f)
        val scaleTarget = percent / 8f + 0.75f
        when {
            heatScale < scaleTarget -> heatScale += 0.05f
            heatScale > scaleTarget -> heatScale -= 0.025f
        }
        if (heatScale > scaleTarget - 0.03f && heatScale < scaleTarget + 0.055f) {
            heatScale = scaleTarget
        }

        val scaledWidth = (width / heatScale).toInt()
        val scaledHeight = (height / heatScale).toInt()
        val tick = mc.player?.ticksExisted ?: 0
        val color = heatColor(percent, locked, tick)

        GlStateManager.pushMatrix()
        GlStateManager.scale(heatScale, heatScale, 1f)
        Gui.drawRect(
            scaledWidth / 2 - 30,
            scaledHeight / 2 + 30,
            scaledWidth / 2 - 30 + (percent * 60f).toInt(),
            scaledHeight / 2 + 34,
            color,
        )
        mc.textureManager.bindTexture(HEAT_BASE)
        // drawRect 会留下热量条的颜色并关闭混合，刻度框要重新设置
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        when {
            !locked -> GlStateManager.color(1f, 1f, 1f, 1f)
            tick % 20 < 10 -> GlStateManager.color(1f, 0.1f, 0.1f, 1f)
            else -> GlStateManager.color(1f, 1f, 0.1f, 1f)
        }
        Gui.drawModalRectWithCustomSizedTexture(scaledWidth / 2 - 64, scaledHeight / 2 - 44, 0f, 0f, 128, 128, 128f, 128f)
        GlStateManager.color(1f, 1f, 1f, 1f)
        val percentText = if (locked) "!OVERHEAT!" else heatPercentFormat.format(percent.toDouble())
        val textColor = if (locked) {
            if (tick % 20 < 10) 0xFFFF0000.toInt() else 0xFFFFFF00.toInt()
        } else {
            0xFFFFFFFF.toInt()
        }
        TACZAsciiFontHelper.drawStringWithShadow(
            mc.fontRenderer,
            percentText,
            (scaledWidth / 2 - TACZAsciiFontHelper.getStringWidth(mc.fontRenderer, percentText) / 2).toFloat(),
            (scaledHeight / 2 + 38).toFloat(),
            textColor,
        )
        GlStateManager.popMatrix()
    }

    private fun renderKillAmountOverlay(event: RenderGameOverlayEvent.Post) {
        if (!LegacyConfigManager.client.killAmountEnable) {
            return
        }
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: return
        if (player.isSpectator || !IGun.mainHandHoldGun(player)) {
            return
        }
        val timeoutMs = (LegacyConfigManager.client.killAmountDurationSecond * 1000.0).toLong().coerceAtLeast(0L)
        val snapshot = LegacyHitFeedbackState.currentKillAmountSnapshot(GunTime.nowMillis(), timeoutMs) ?: return
        val width = event.resolution.scaledWidth
        val height = event.resolution.scaledHeight
        val fontWidth = TACZAsciiFontHelper.getStringWidth(mc.fontRenderer, snapshot.text)

        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        GlStateManager.pushMatrix()
        GlStateManager.scale(0.5f, 0.5f, 1f)
        TACZAsciiFontHelper.drawStringWithShadow(mc.fontRenderer, snapshot.text, (width - fontWidth / 2f).toInt().toFloat(), (height - 45) * 2f - 1f, snapshot.color)
        GlStateManager.popMatrix()
        GlStateManager.disableBlend()
    }

    /** 上游 InteractKeyTextOverlay */
    private fun renderInteractPrompt(event: RenderGameOverlayEvent.Post): Unit {
        if (LegacyConfigManager.client.disableInteractHudText) {
            return
        }
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: return
        val hit = mc.objectMouseOver ?: return
        if (player.isSpectator) {
            return
        }
        when (hit.typeOfHit) {
            RayTraceResult.Type.BLOCK -> renderBlockPrompt(event, mc, player, hit)
            RayTraceResult.Type.ENTITY -> {
                val entity = hit.entityHit ?: return
                if (IGun.mainHandHoldGun(player) && EntityList.getKey(entity)?.let(InteractKeyConfigRead::canInteractEntity) == true) {
                    drawInteractText(event, interactKeyName(), null)
                }
            }
            else -> Unit
        }
    }

    private fun renderBlockPrompt(event: RenderGameOverlayEvent.Post, mc: Minecraft, player: EntityPlayerSP, hit: RayTraceResult) {
        val pos = hit.blockPos ?: return
        val state = player.world.getBlockState(pos)
        val block = state.block
        val holdingGun = IGun.mainHandHoldGun(player)
        if (block is LegacyGunDisplayCaseBlock) {
            if (!holdingGun || state.getValue(LegacyGunDisplayCaseBlock.LOCKED)) {
                return
            }
            val slot = LegacyGunDisplayCaseBlock.slotAt(state, hit.hitVec.x - pos.x, hit.hitVec.y - pos.y, hit.hitVec.z - pos.z)
            val displayCase = player.world.getTileEntity(pos) as? GunDisplayCaseTileEntity ?: return
            if (slot >= 0 && (!displayCase.getItem(slot).isEmpty || GunPegboardItemConfigRead.canPlace(player.heldItemMainhand))) {
                drawInteractText(event, interactKeyName(), null)
            }
            return
        }
        if (block is LegacyAmmoStorageBlock && holdingGun) {
            drawInteractText(event, interactKeyName(), I18n.translateToLocal("gui.tacz.interact_key.text.ammo_storage_pickup"))
            return
        }
        if (!InteractKeyConfigRead.canInteractBlock(block)) {
            return
        }
        val canFilterTable = block is LegacyGunSmithTableBlock && LegacyGunSmithingRuntime.canFilterByHeldItem(player.heldItemMainhand)
        val subtitle = if (canFilterTable && LegacyConfigManager.client.autoSelectGunSmithTableFilter) {
            I18n.translateToLocal("gui.tacz.interact_key.text.gun_smith_table_filter")
        } else {
            null
        }
        if (holdingGun) {
            drawInteractText(event, interactKeyName(), subtitle)
        } else if (canFilterTable) {
            drawInteractText(event, prettyKeyName(mc.gameSettings.keyBindUseItem.displayName), subtitle)
        }
    }

    private fun interactKeyName(): String = prettyKeyName(LegacyKeyBindings.INTERACT.displayName)

    private fun drawInteractText(event: RenderGameOverlayEvent.Post, keyName: String, subtitle: String?): Unit {
        val font = Minecraft.getMinecraft().fontRenderer
        val width = event.resolution.scaledWidth
        val height = event.resolution.scaledHeight
        val title = I18n.translateToLocalFormatted("gui.tacz.interact_key.text.desc", keyName)
        TACZAsciiFontHelper.drawString(font, title, ((width - TACZAsciiFontHelper.getStringWidth(font, title)) / 2f).toInt(), (height / 2f - 25f).toInt(), 0xFFFF55)
        if (subtitle != null) {
            TACZAsciiFontHelper.drawString(font, subtitle, ((width - TACZAsciiFontHelper.getStringWidth(font, subtitle)) / 2f).toInt(), (height / 2f - 14f).toInt(), 0xAAAAAA)
        }
    }

    private fun prettyKeyName(keyName: String): String {
        if (keyName.isBlank()) {
            return keyName
        }
        return keyName.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

    private fun heatColor(percent: Float, locked: Boolean, tickCount: Int): Int {
        if (locked) {
            return if (tickCount % 20 < 10) 0x9FFF0000.toInt() else 0x9FFFFF00.toInt()
        }
        if (percent < 0.4f) {
            return 0x9FFFFFFF.toInt()
        }
        return if (percent <= 0.65f) {
            lerpColor((percent * 4f - 1.6f).coerceIn(0f, 1f), 0x9FFFFFFF.toInt(), 0x9FFFFF00.toInt())
        } else {
            lerpColor(((percent - 0.65f) / 0.35f).coerceIn(0f, 1f), 0x9FFFFF00.toInt(), 0x9FFF0000.toInt())
        }
    }

    private fun lerpColor(progress: Float, start: Int, end: Int): Int {
        val clamped = MathHelper.clamp(progress, 0f, 1f)
        val a = ((start ushr 24 and 0xFF) + ((end ushr 24 and 0xFF) - (start ushr 24 and 0xFF)) * clamped).toInt()
        val r = ((start ushr 16 and 0xFF) + ((end ushr 16 and 0xFF) - (start ushr 16 and 0xFF)) * clamped).toInt()
        val g = ((start ushr 8 and 0xFF) + ((end ushr 8 and 0xFF) - (start ushr 8 and 0xFF)) * clamped).toInt()
        val b = ((start and 0xFF) + ((end and 0xFF) - (start and 0xFF)) * clamped).toInt()
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}
