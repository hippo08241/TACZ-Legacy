package com.tacz.legacy.client.gui

import com.tacz.legacy.common.block.entity.AmmoStorageTileEntity
import com.tacz.legacy.common.inventory.AmmoStorageContainer
import com.tacz.legacy.common.inventory.AmmoStorageEntry
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessageAmmoStorageClick
import net.minecraft.client.gui.Gui
import net.minecraft.client.gui.inventory.GuiContainer
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.client.resources.I18n
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.TextFormatting
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * 弹药储存箱界面（上游 AmmoStorageScreen）：上方显示容量与种类，中间 3x9 虚拟格子显示每种弹药与数量。
 * 左键取一组 / 右键取半组 / Shift 点击直接放进背包；光标拿着弹药点格子区域则放入（右键只放 1 个）。
 * 背包里的弹药 Shift 点击会直接存入。
 */
@SideOnly(Side.CLIENT)
internal class AmmoStorageScreen(private val storageContainer: AmmoStorageContainer, private val title: String) : GuiContainer(storageContainer) {
    init {
        xSize = 176
        ySize = 114 + AmmoStorageContainer.STORAGE_ROWS * 18 + AmmoStorageContainer.STATUS_HEIGHT
    }

    override fun drawScreen(mouseX: Int, mouseY: Int, partialTicks: Float) {
        drawDefaultBackground()
        super.drawScreen(mouseX, mouseY, partialTicks)
        val cell = cellAt(mouseX, mouseY)
        val entry = storageContainer.entries.getOrNull(cell)
        if (cell >= 0 && entry != null && mc.player.inventory.itemStack.isEmpty) {
            val lines = getItemToolTip(entry.sample).toMutableList()
            lines.add(TextFormatting.GRAY.toString() + I18n.format("gui.tacz.ammo_storage.count", entry.count))
            lines.add(TextFormatting.GRAY.toString() + I18n.format("gui.tacz.ammo_storage.remaining", entry.remaining))
            drawHoveringText(lines, mouseX, mouseY)
        } else {
            renderHoveredToolTip(mouseX, mouseY)
        }
    }

    override fun drawGuiContainerBackgroundLayer(partialTicks: Float, mouseX: Int, mouseY: Int) {
        GlStateManager.color(1f, 1f, 1f, 1f)
        mc.textureManager.bindTexture(CONTAINER_TEXTURE)
        val status = AmmoStorageContainer.STATUS_HEIGHT
        val rows = AmmoStorageContainer.STORAGE_ROWS * 18
        // 标题栏 + 状态栏（把背景的一行像素拉伸填满） + 3 行格子 + 玩家背包
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, xSize, 17)
        Gui.drawScaledCustomSizeModalRect(guiLeft, guiTop + 17, 0f, 7f, xSize, 1, xSize, status, 256f, 256f)
        drawTexturedModalRect(guiLeft, guiTop + 17 + status, 0, 17, xSize, rows)
        drawTexturedModalRect(guiLeft, guiTop + 17 + status + rows, 0, 125, xSize, 97)
    }

    override fun drawGuiContainerForegroundLayer(mouseX: Int, mouseY: Int) {
        fontRenderer.drawString(title, 8, 6, 0x404040)
        fontRenderer.drawString(
            I18n.format("gui.tacz.ammo_storage.capacity_detail", storageContainer.usedStacks, storageContainer.capacityStacks), 8, 19, 0x404040,
        )
        fontRenderer.drawString(
            I18n.format("gui.tacz.ammo_storage.types", storageContainer.entries.size, AmmoStorageTileEntity.MAX_AMMO_TYPES), 8, 30, 0x404040,
        )
        fontRenderer.drawString(I18n.format("container.inventory"), 8, ySize - 94, 0x404040)
        RenderHelper.enableGUIStandardItemLighting()
        storageContainer.entries.forEachIndexed { index, entry ->
            if (index >= AmmoStorageContainer.STORAGE_ROWS * AmmoStorageContainer.STORAGE_COLUMNS) return@forEachIndexed
            val x = 8 + (index % AmmoStorageContainer.STORAGE_COLUMNS) * 18
            val y = AmmoStorageContainer.STORAGE_Y + (index / AmmoStorageContainer.STORAGE_COLUMNS) * 18
            itemRender.renderItemAndEffectIntoGUI(entry.sample, x, y)
            itemRender.renderItemOverlayIntoGUI(fontRenderer, entry.sample, x, y, formatCount(entry.count))
        }
        RenderHelper.disableStandardItemLighting()
        val hovered = cellAt(mouseX, mouseY)
        if (hovered >= 0) {
            val x = 8 + (hovered % AmmoStorageContainer.STORAGE_COLUMNS) * 18
            val y = AmmoStorageContainer.STORAGE_Y + (hovered / AmmoStorageContainer.STORAGE_COLUMNS) * 18
            GlStateManager.disableLighting()
            GlStateManager.disableDepth()
            drawGradientRect(x, y, x + 16, y + 16, -0x7f000001, -0x7f000001)
            GlStateManager.enableDepth()
        }
    }

    override fun mouseClicked(mouseX: Int, mouseY: Int, mouseButton: Int) {
        val cell = cellAt(mouseX, mouseY)
        if (cell >= 0 && (mouseButton == 0 || mouseButton == 1)) {
            val entry: AmmoStorageEntry? = storageContainer.entries.getOrNull(cell)
            val action = when {
                isShiftKeyDown() -> AmmoStorageContainer.ACTION_QUICK_MOVE
                mouseButton == 1 -> AmmoStorageContainer.ACTION_PICKUP_HALF
                else -> AmmoStorageContainer.ACTION_PICKUP
            }
            TACZNetworkHandler.sendToServer(ClientMessageAmmoStorageClick(storageContainer.windowId, entry?.id ?: -1, action))
            return
        }
        super.mouseClicked(mouseX, mouseY, mouseButton)
    }

    /** 鼠标所在的虚拟格子编号（相对界面左上角）；不在格子区域时为 -1 */
    private fun cellAt(mouseX: Int, mouseY: Int): Int {
        val localX = mouseX - guiLeft - 7
        val localY = mouseY - guiTop - AmmoStorageContainer.STORAGE_Y + 1
        if (localX < 0 || localY < 0) {
            return -1
        }
        val col = localX / 18
        val row = localY / 18
        if (col >= AmmoStorageContainer.STORAGE_COLUMNS || row >= AmmoStorageContainer.STORAGE_ROWS) {
            return -1
        }
        return row * AmmoStorageContainer.STORAGE_COLUMNS + col
    }

    private companion object {
        val CONTAINER_TEXTURE: ResourceLocation = ResourceLocation("textures/gui/container/generic_54.png")

        fun formatCount(count: Long): String = when {
            count >= 1_000_000 -> "%.1fM".format(count / 1_000_000.0)
            count >= 10_000 -> "${count / 1000}k"
            count >= 1_000 -> "%.1fk".format(count / 1000.0)
            else -> count.toString()
        }
    }
}
