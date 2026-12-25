package com.tacz.legacy.client.event

import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import com.tacz.legacy.common.item.TooltipMarkers
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Gui
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.TextFormatting
import net.minecraftforge.client.event.RenderTooltipEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * 按 [TooltipMarkers] 的标记给物品提示补画上游 TooltipComponent 里的图形：
 * 弹药图标、配件支持的枪械图标网格与蓝色标题条、激光颜色文字。
 */
@SideOnly(Side.CLIENT)
internal object TooltipDecorationHandler {
    private const val SUPPORT_HEADER_BACKGROUND: Int = 0x8F00B0FF.toInt()
    private const val SUPPORT_HEADER_TEXT: Int = 0xE3F2FD

    @Volatile
    private var stackCache: Pair<TACZRuntimeSnapshot, MutableMap<String, ItemStack>>? = null

    @SubscribeEvent
    fun onPostBackground(event: RenderTooltipEvent.PostBackground) {
        forEachMarkedLine(event.lines, event.y) { kind, _, lineY ->
            if (kind == TooltipMarkers.SUPPORT_HEADER) {
                Gui.drawRect(event.x - 2, lineY - 2, event.x + event.width, lineY + 9, SUPPORT_HEADER_BACKGROUND)
            }
        }
    }

    @SubscribeEvent
    fun onPostText(event: RenderTooltipEvent.PostText) {
        val stack = event.stack
        if (stack.isEmpty) {
            return
        }
        forEachMarkedLine(event.lines, event.y) { kind, line, lineY ->
            when (kind) {
                TooltipMarkers.AMMO_ICON -> ammoStackFor(stack)?.let { renderItem(it, event.x, lineY) }
                TooltipMarkers.GUN_GRID -> {
                    val attachment = stack.item as? IAttachment ?: return@forEachMarkedLine
                    LegacyRuntimeTooltipSupport.supportGunIds(attachment.getAttachmentId(stack)).forEachIndexed { index, gunId ->
                        val x = event.x + index % TooltipMarkers.GRID_COLUMNS * 16
                        val y = lineY + index / TooltipMarkers.GRID_COLUMNS * TooltipMarkers.GRID_ROW_HEIGHT
                        renderItem(gunStack(gunId), x, y)
                    }
                }
                TooltipMarkers.COLORED_TEXT -> LegacyRuntimeTooltipSupport.attachmentLaserColor(stack)?.let { rgb ->
                    redrawText(event, line, lineY, rgb)
                }
                TooltipMarkers.SUPPORT_HEADER -> redrawText(event, line, lineY, SUPPORT_HEADER_TEXT)
            }
        }
    }

    /** 与 GuiUtils.drawHoveringText 的排版一致：每行 10 像素，标题行后多空 2 像素。 */
    private inline fun forEachMarkedLine(lines: List<String>, top: Int, action: (Char, String, Int) -> Unit) {
        lines.forEachIndexed { index, line ->
            val kind = TooltipMarkers.kindOf(line) ?: return@forEachIndexed
            val lineY = top + index * 10 + if (index > 0) 2 else 0
            action(kind, line, lineY)
        }
    }

    private fun redrawText(event: RenderTooltipEvent.PostText, line: String, lineY: Int, rgb: Int) {
        val text = TextFormatting.getTextWithoutFormattingCodes(line) ?: return
        // 文字形状完全相同，直接按真实颜色盖在原来的字上
        event.fontRenderer.drawStringWithShadow(text, event.x.toFloat(), lineY.toFloat(), rgb or (0xFF shl 24))
    }

    private fun ammoStackFor(stack: ItemStack): ItemStack? {
        val ammoId = when (val item = stack.item) {
            is IGun -> GunDataAccessor.getGunData(item.getGunId(stack))?.ammoId
            is IAmmoBox -> item.getAmmoId(stack)
            else -> null
        } ?: return null
        if (ammoId == DefaultAssets.EMPTY_AMMO_ID) {
            return null
        }
        return cachedStack("ammo|$ammoId") {
            ItemStack(LegacyItems.AMMO).also { LegacyItems.AMMO.setAmmoId(it, ammoId) }
        }
    }

    private fun gunStack(gunId: ResourceLocation): ItemStack =
        cachedStack("gun|$gunId") {
            ItemStack(LegacyItems.MODERN_KINETIC_GUN).also { LegacyItems.MODERN_KINETIC_GUN.setGunId(it, gunId) }
        }

    private inline fun cachedStack(key: String, create: () -> ItemStack): ItemStack {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val cache = stackCache?.takeIf { it.first === snapshot }?.second
            ?: HashMap<String, ItemStack>().also { stackCache = snapshot to it }
        return cache.getOrPut(key, create)
    }

    private fun renderItem(stack: ItemStack, x: Int, y: Int) {
        val renderItem = Minecraft.getMinecraft().renderItem
        // 提示框背景画在 z=300，图标要在它之上
        val oldZ = renderItem.zLevel
        renderItem.zLevel = 300.0f
        GlStateManager.pushMatrix()
        GlStateManager.enableDepth()
        RenderHelper.enableGUIStandardItemLighting()
        GlStateManager.enableRescaleNormal()
        renderItem.renderItemAndEffectIntoGUI(stack, x, y)
        GlStateManager.disableRescaleNormal()
        RenderHelper.disableStandardItemLighting()
        GlStateManager.disableDepth()
        GlStateManager.popMatrix()
        renderItem.zLevel = oldZ
    }
}
