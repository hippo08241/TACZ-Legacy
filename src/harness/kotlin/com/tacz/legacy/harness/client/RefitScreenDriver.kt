package com.tacz.legacy.harness.client

import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.client.gui.GunRefitScreen
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.harness.FocusedSmokeRuntime
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.client.gui.GuiButton
import net.minecraft.util.ResourceLocation
import java.awt.Color

/** 像玩家一样操作改装界面：展开属性图、选槽位、装配件、拖动激光颜色 */
internal object RefitScreenDriver {
    private const val MAGENTA: Int = 0xFF00FF
    private const val CYAN: Int = 0x00FFFF

    /** 滑块手柄宽度的一半（GunRefitScreen.ColorSliderButton） */
    private const val SLIDER_INSET: Int = 4

    /** 切换属性图，返回切换后是否隐藏 */
    fun toggleProperties(screen: GunRefitScreen): Boolean {
        button(screen, GunRefitScreen.BUTTON_TOGGLE_PROPERTIES)?.let { HarnessAccess.press(screen, it) }
        return GunRefitScreen.HIDE_GUN_PROPERTY_PANEL
    }

    /** 选中一个有配件可看的槽位：指定的类型、当前的槽位、第一个可用的槽位依次尝试 */
    fun selectType(screen: GunRefitScreen, player: EntityPlayerSP): AttachmentType? {
        val allowed = screen.allowedAttachmentTypes()
        fun useful(type: AttachmentType) = type != AttachmentType.NONE && type in allowed &&
            (!LegacyGunRefitRuntime.displayedAttachment(player.heldItemMainhand, type).isEmpty || screen.compatibleCandidates(player, type).isNotEmpty())

        val chosen = preferredType()?.takeIf(::useful)
            ?: screen.selectedType.takeIf(::useful)
            ?: allowed.firstOrNull(::useful)
            ?: allowed.firstOrNull()
            ?: return null
        return chosen.takeIf(screen::changeSelectedType)
    }

    /** 装上指定的配件；没有指定时激光槽选最长的可调色激光，其余槽位选第一个 */
    fun installCandidate(screen: GunRefitScreen, player: EntityPlayerSP): ResourceLocation? {
        val candidates = screen.compatibleCandidates(player)
        val preferred = FocusedSmokeRuntime.preferredRefitAttachmentId
        val chosen = candidates.firstOrNull { preferred != null && attachmentId(it) == preferred }
            ?: candidates.takeIf { screen.selectedType == AttachmentType.LASER }?.let(::longestEditableLaser)
            ?: candidates.firstOrNull()
            ?: return null
        return screen.sendInstallCandidate(player, chosen)
    }

    fun selectedAttachmentId(screen: GunRefitScreen, player: EntityPlayerSP): ResourceLocation? {
        val stack = player.heldItemMainhand
        return if (screen.selectedType == AttachmentType.NONE) null else IGun.getIGunOrNull(stack)?.getAttachmentId(stack, screen.selectedType)
    }

    /** 把激光颜色拖到离当前颜色较远的品红或青色，返回改后的颜色 */
    fun dragLaserColor(screen: GunRefitScreen): Int? {
        val current = screen.currentEditableLaserColor() ?: return null
        val target = Color(listOf(MAGENTA, CYAN).maxByOrNull { distanceSquared(current, it) }!!)
        val hsb = Color.RGBtoHSB(target.red, target.green, target.blue, null)
        drag(screen, GunRefitScreen.BUTTON_HUE_SLIDER, hsb[0])
        drag(screen, GunRefitScreen.BUTTON_SATURATION_SLIDER, hsb[1])
        return screen.currentEditableLaserColor()
    }

    private fun drag(screen: GunRefitScreen, id: Int, value: Float) {
        val slider = button(screen, id) ?: return
        val x = slider.x + SLIDER_INSET + ((slider.width - SLIDER_INSET * 2) * value).toInt()
        HarnessAccess.click(screen, x, slider.y + slider.height / 2)
        slider.mouseReleased(x, slider.y + slider.height / 2)
    }

    private fun button(screen: GunRefitScreen, id: Int): GuiButton? = HarnessAccess.buttons(screen).firstOrNull { it.id == id }

    private fun attachmentId(candidate: GunRefitScreen.RefitCandidate): ResourceLocation? =
        (candidate.stack.item as? IAttachment)?.getAttachmentId(candidate.stack)

    private fun longestEditableLaser(candidates: List<GunRefitScreen.RefitCandidate>): GunRefitScreen.RefitCandidate? {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        return candidates.mapNotNull { candidate ->
            val id = attachmentId(candidate) ?: return@mapNotNull null
            TACZGunPackPresentation.resolveAttachmentLaserConfig(snapshot, id)?.takeIf { it.canEdit }?.let { Triple(candidate, id, it.length) }
        }.maxWithOrNull(compareBy({ it.second.namespace == "tacz" }, { it.third }))?.first
    }

    private fun preferredType(): AttachmentType? {
        val name = System.getProperty("tacz.focusedSmoke.refitType") ?: return null
        return AttachmentType.values().firstOrNull { it.serializedName.equals(name, ignoreCase = true) || it.name.equals(name, ignoreCase = true) }
    }

    private fun distanceSquared(first: Int, second: Int): Int = listOf(16, 8, 0).sumOf { shift ->
        val delta = (first shr shift and 0xFF) - (second shr shift and 0xFF)
        delta * delta
    }
}
