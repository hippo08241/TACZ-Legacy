package com.tacz.legacy.addon.scope.client

import com.tacz.legacy.addon.scope.ScopePipConfig
import com.tacz.legacy.addon.scope.ScopeSettings
import com.tacz.legacy.addon.scope.VariableZoom
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.client.gameplay.LegacyClientGunAnimationDriver
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.integration.shaderpack.ShaderPacks
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.OpenGlHelper
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.TextComponentTranslation
import net.minecraftforge.client.event.MouseEvent
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import org.lwjgl.input.Keyboard
import java.util.Locale

/**
 * 附加内容：瞄准时只放大瞄具镜片里的画面（对应 1.20.1 的 TACZ: Realistic Scopes Overhaul）。
 * 只参考了它的规则和数值，代码是自己写的；画面见 [ScopePipRenderer]。
 *
 * 启用后镜片以外的世界只放大到机械瞄具的倍率，变倍瞄具可以用滚轮调节。
 */
public object ScopePip {
    /** 一把枪上正在使用的瞄具 */
    internal class Optic(val id: ResourceLocation, val settings: ScopeSettings, val baseZoom: Float, val zoomNumber: Int)

    private class ZoomState(val zoom: VariableZoom, var zoomNumber: Int, var lastUpdate: Long)

    private val config: ScopePipConfig
        get() = LegacyConfigManager.addons.scope

    /** 每种变倍瞄具上次使用的倍率 */
    private val zooms = HashMap<ResourceLocation, ZoomState>()

    internal fun init(): Unit = MinecraftForge.EVENT_BUS.register(this)

    /** 这把枪现在应该用镜片内放大时返回它的瞄具，否则为 null（整个画面照常放大） */
    internal fun opticOf(gun: ItemStack): Optic? {
        if (!config.enabled || ShaderPacks.isInUse() || !OpenGlHelper.isFramebufferEnabled()) {
            return null
        }
        val mc = Minecraft.getMinecraft()
        if (mc.gameSettings.thirdPersonView != 0 || mc.renderViewEntity !== mc.player) {
            return null
        }
        val iGun = gun.item as? IGun ?: return null
        var scope = iGun.getAttachment(gun, AttachmentType.SCOPE)
        if (scope.isEmpty) {
            scope = iGun.getBuiltinAttachment(gun, AttachmentType.SCOPE)
        }
        val attachment = IAttachment.getIAttachmentOrNull(scope) ?: return null
        val id = attachment.getAttachmentId(scope).takeIf { it != DefaultAssets.EMPTY_ATTACHMENT_ID } ?: return null
        if (TACZClientAssetManager.getAttachmentIndex(id)?.isScope != true) {
            return null
        }
        val settings = config.settingsOf(id)
        val zoom = iGun.getAimingZoom(gun)
        // 带两种视图的瞄具切到低倍那一面时看的是上面的红点，不是镜片
        if (!settings.variable && zoom < config.minimumZoom) {
            return null
        }
        return Optic(id, settings, zoom, attachment.getZoomNumber(scope))
    }

    /** 镜片以外的世界使用的倍率 */
    @JvmStatic
    public fun worldZoom(gun: ItemStack, zoom: Float): Float {
        opticOf(gun) ?: return zoom
        if (config.surroundingZoom > 0.0) {
            return config.surroundingZoom.toFloat()
        }
        val iron = LegacyClientGunAnimationDriver.resolveDisplayInstance(gun)?.ironZoom ?: 1f
        return if (iron > 1f) iron else DEFAULT_SURROUNDING_ZOOM
    }

    /** 透过瞄具看到的倍率，用于鼠标灵敏度 */
    internal fun aimingZoom(gun: ItemStack, zoom: Float): Float = opticOf(gun)?.let(::currentZoom) ?: zoom

    /** 瞄准时枪械模型的视野；没有设置时返回 [fov] */
    @JvmStatic
    public fun modelFov(gun: ItemStack, fov: Float): Float {
        val optic = opticOf(gun) ?: return fov
        return optic.settings.modelFov ?: config.modelFov.toFloat().takeIf { it > 0f } ?: fov
    }

    /** 上游的放大强度：1 倍以上的部分乘以 OpticScale */
    internal fun magnification(optic: Optic): Float {
        val zoom = currentZoom(optic)
        val scale = optic.settings.opticScale ?: config.opticScale.toFloat()
        return if (zoom <= 1f) zoom.coerceAtLeast(0.1f) else 1f + (zoom - 1f) * scale
    }

    private fun currentZoom(optic: Optic): Float {
        if (!optic.settings.variable) {
            return optic.baseZoom
        }
        val state = zoomState(optic)
        val now = System.nanoTime()
        state.zoom.advance((now - state.lastUpdate) / 1.0e9f)
        state.lastUpdate = now
        return state.zoom.current
    }

    private fun zoomState(optic: Optic): ZoomState {
        val (min, max) = rangeOf(optic)
        val state = zooms.getOrPut(optic.id) { ZoomState(VariableZoom(min), optic.zoomNumber, System.nanoTime()) }
        if (state.zoomNumber != optic.zoomNumber) {
            // 用切换倍率键换到枪包里写的某一档
            state.zoomNumber = optic.zoomNumber
            state.zoom.set(optic.baseZoom)
        }
        if (state.zoom.target !in min..max) {
            state.zoom.set(state.zoom.target.coerceIn(min, max))
        }
        return state
    }

    /** 没有设置范围时，从枪包写的各档倍率推算；只有一档时从 1 倍开始 */
    private fun rangeOf(optic: Optic): Pair<Float, Float> {
        val zooms = TACZClientAssetManager.getAttachmentIndex(optic.id)?.zoom ?: floatArrayOf(optic.baseZoom)
        val min = optic.settings.minZoom ?: if (zooms.size < 2) 1f else zooms.minOrNull()!!.let { if (it <= 1.35f) 1f else it }
        val max = optic.settings.maxZoom ?: maxOf(2f, zooms.maxOrNull() ?: 2f)
        return min to max.coerceAtLeast(min)
    }

    /** 瞄准时滚轮调节变倍瞄具，不切换快捷栏 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public fun onMouse(event: MouseEvent) {
        if (event.dwheel == 0 || !config.enabled || !config.mouseWheelZoom) {
            return
        }
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: return
        if (mc.currentScreen != null || !IGunOperator.fromLivingEntity(player).getSynIsAiming()) {
            return
        }
        if (config.requireAlt && !Keyboard.isKeyDown(Keyboard.KEY_LMENU) && !Keyboard.isKeyDown(Keyboard.KEY_RMENU)) {
            return
        }
        val optic = opticOf(player.heldItemMainhand)?.takeIf { it.settings.variable } ?: return
        val (min, max) = rangeOf(optic)
        val zoom = zoomState(optic).zoom
        zoom.turn(if (event.dwheel > 0) 1 else -1, min, max, optic.settings.clicks)
        event.isCanceled = true
        if (config.zoomMessage) {
            player.sendStatusMessage(TextComponentTranslation("message.tacz.addon.scope.zoom", String.format(Locale.ROOT, "%.1f", zoom.target)), true)
        }
    }

    private const val DEFAULT_SURROUNDING_ZOOM: Float = 1.25f
}
