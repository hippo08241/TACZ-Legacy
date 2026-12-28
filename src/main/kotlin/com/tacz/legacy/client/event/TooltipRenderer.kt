package com.tacz.legacy.client.event

import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.item.AmmoStorageItem
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import com.tacz.legacy.common.item.TooltipLayout
import com.tacz.legacy.common.item.TooltipLineKind
import com.tacz.legacy.common.item.TooltipMarkers
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.SnapshotScopedCache
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.FontRenderer
import net.minecraft.client.gui.Gui
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.TextFormatting
import net.minecraftforge.client.event.RenderTooltipEvent
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.client.config.GuiUtils
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * 绘制带 [TooltipMarkers] 标记的物品提示，排版（间距、宽度、位置、无阴影文字）与上游 1.20.1 相同。
 * 其他模组的提示行照常显示，RenderTooltipEvent 的 Color / PostBackground / PostText 也照常触发。
 */
@SideOnly(Side.CLIENT)
internal object TooltipRenderer {
    private const val Z_LEVEL: Int = 300
    private const val BACKGROUND: Int = 0xF0100010.toInt()
    private const val BORDER_START: Int = 0x505000FF
    private const val BORDER_END: Int = 0x5028007F
    private const val SUPPORT_HEADER_BACKGROUND: Int = 0x8F00B0FF.toInt()

    private val stackCache = SnapshotScopedCache<String, ItemStack>()

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun onPreTooltip(event: RenderTooltipEvent.Pre) {
        if (event.lines.none { TooltipMarkers.kindOf(it) != null }) {
            return
        }
        event.isCanceled = true
        val stack = event.stack
        val font = event.fontRenderer
        val lines = wrapPlainLines(event.lines, event.x, event.screenWidth, event.maxWidth, font)
        val gridGuns = if (lines.any { TooltipMarkers.kindOf(it) == TooltipLineKind.GUN_GRID }) supportGuns(stack) else emptyList()
        val layout = TooltipLayout.of(lines, gridGuns.size, font::getStringWidth)
        val x = TooltipLayout.left(event.x, layout.width, event.screenWidth)
        val y = TooltipLayout.top(event.y, layout.height, event.screenHeight)

        GlStateManager.disableRescaleNormal()
        RenderHelper.disableStandardItemLighting()
        GlStateManager.disableLighting()
        GlStateManager.disableDepth()
        drawBackground(stack, lines, layout, x, y, font)
        MinecraftForge.EVENT_BUS.post(RenderTooltipEvent.PostBackground(stack, lines, x, y, font, layout.width, layout.height))
        layout.lines.forEach { drawText(stack, it, layout, x, y, font) }
        drawIcons(stack, layout, gridGuns, x, y)
        MinecraftForge.EVENT_BUS.post(RenderTooltipEvent.PostText(stack, lines, x, y, font, layout.width, layout.height))
        GlStateManager.enableLighting()
        GlStateManager.enableDepth()
        RenderHelper.enableStandardItemLighting()
        GlStateManager.enableRescaleNormal()
    }

    /** 上游只有普通文字行参与折行，标记行（TooltipComponent）保持原样 */
    private fun wrapPlainLines(lines: List<String>, mouseX: Int, screenWidth: Int, maxWidth: Int, font: FontRenderer): List<String> {
        val plainWidth = lines.filter { TooltipMarkers.kindOf(it) == null }.maxOfOrNull(font::getStringWidth) ?: 0
        var wrapWidth = TooltipLayout.wrapWidth(plainWidth, mouseX, screenWidth)
        if (maxWidth > 0 && (wrapWidth ?: plainWidth) > maxWidth) {
            wrapWidth = maxWidth
        }
        val limit = wrapWidth ?: return lines
        return lines.flatMap { if (TooltipMarkers.kindOf(it) == null) font.listFormattedStringToWidth(it, limit) else listOf(it) }
    }

    private fun drawBackground(stack: ItemStack, lines: List<String>, layout: TooltipLayout, x: Int, y: Int, font: FontRenderer) {
        val colors = RenderTooltipEvent.Color(stack, lines, x, y, font, BACKGROUND, BORDER_START, BORDER_END)
        MinecraftForge.EVENT_BUS.post(colors)
        val left = x - 3
        val top = y - 3
        val right = x + layout.width + 3
        val bottom = y + layout.height + 3
        fun fill(x1: Int, y1: Int, x2: Int, y2: Int, start: Int, end: Int = start) = GuiUtils.drawGradientRect(Z_LEVEL, x1, y1, x2, y2, start, end)
        fill(left, top - 1, right, top, colors.background)
        fill(left, bottom, right, bottom + 1, colors.background)
        fill(left, top, right, bottom, colors.background)
        fill(left - 1, top, left, bottom, colors.background)
        fill(right, top, right + 1, bottom, colors.background)
        fill(left, top + 1, left + 1, bottom - 1, colors.borderStart, colors.borderEnd)
        fill(right - 1, top + 1, right, bottom - 1, colors.borderStart, colors.borderEnd)
        fill(left, top, right, top + 1, colors.borderStart)
        fill(left, bottom - 1, right, bottom, colors.borderEnd)
    }

    private fun drawText(stack: ItemStack, line: TooltipLayout.Line, layout: TooltipLayout, x: Int, y: Int, font: FontRenderer) {
        val kind = line.kind
        val textY = (y + line.y).toFloat()
        if (kind == null) {
            font.drawStringWithShadow(line.text, x.toFloat(), textY, -1)
            return
        }
        if (kind == TooltipLineKind.SUPPORT_HEADER) {
            Gui.drawRect(x, y + line.y - 2, x + layout.componentWidth, y + line.y + 9, SUPPORT_HEADER_BACKGROUND)
        }
        val laserColor = if (kind == TooltipLineKind.LASER_COLOR) LegacyRuntimeTooltipSupport.attachmentLaserColor(stack) else null
        // 激光颜色行：去掉近似的格式色，按真实颜色画
        val text = if (laserColor != null) TextFormatting.getTextWithoutFormattingCodes(line.text) ?: line.text else line.text
        val color = (laserColor ?: kind.color) or (0xFF shl 24)
        font.drawString(text, (x + kind.indent).toFloat(), textY, color, kind.shadow)
    }

    private fun drawIcons(stack: ItemStack, layout: TooltipLayout, gridGuns: List<ItemStack>, x: Int, y: Int) {
        val ammoLines = layout.lines.filter { it.kind?.iconOffset != null }
        if (ammoLines.isNotEmpty()) {
            val ammos = ammoIcons(stack)
            ammoLines.forEachIndexed { index, line ->
                ammos.getOrNull(index)?.let { renderItem(it, x, y + line.y + (line.kind?.iconOffset ?: 0)) }
            }
        }
        val grid = layout.lines.firstOrNull { it.kind == TooltipLineKind.GUN_GRID } ?: return
        gridGuns.forEachIndexed { index, gun ->
            val column = index % TooltipLayout.GRID_COLUMNS
            val row = index / TooltipLayout.GRID_COLUMNS
            renderItem(gun, x + 2 + column * TooltipLayout.GRID_CELL_WIDTH, y + grid.y + row * TooltipLayout.GRID_ROW_HEIGHT)
        }
    }

    private fun ammoIcons(stack: ItemStack): List<ItemStack> {
        val item = stack.item
        if (item is AmmoStorageItem) {
            return item.tooltipContents(stack).map { it.first }
        }
        val ammoId = when (item) {
            is IGun -> GunDataAccessor.getGunData(item.getGunId(stack))?.ammoId
            is IAmmoBox -> item.getAmmoId(stack)
            else -> null
        }
        if (ammoId == null || ammoId == DefaultAssets.EMPTY_AMMO_ID) {
            return emptyList()
        }
        return listOf(cachedStack("ammo|$ammoId") { ItemStack(LegacyItems.AMMO).also { LegacyItems.AMMO.setAmmoId(it, ammoId) } })
    }

    private fun supportGuns(stack: ItemStack): List<ItemStack> {
        val attachment = stack.item as? IAttachment ?: return emptyList()
        return LegacyRuntimeTooltipSupport.supportGunIds(attachment.getAttachmentId(stack)).map(::gunStack)
    }

    private fun gunStack(gunId: ResourceLocation): ItemStack =
        cachedStack("gun|$gunId") {
            ItemStack(LegacyItems.MODERN_KINETIC_GUN).also { LegacyItems.MODERN_KINETIC_GUN.setGunId(it, gunId) }
        }

    private fun cachedStack(key: String, create: () -> ItemStack): ItemStack =
        stackCache.get(TACZGunPackRuntimeRegistry.getSnapshot(), key, create)

    private fun renderItem(stack: ItemStack, x: Int, y: Int) {
        val renderItem = Minecraft.getMinecraft().renderItem
        // 提示框背景画在 z=300，图标要在它之上
        val oldZ = renderItem.zLevel
        renderItem.zLevel = Z_LEVEL.toFloat()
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
