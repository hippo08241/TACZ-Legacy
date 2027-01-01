package com.tacz.legacy.client.gui

import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.client.foundation.TACZAsciiFontHelper
import net.minecraft.client.Minecraft
import net.minecraft.client.audio.PositionedSoundRecord
import net.minecraft.client.gui.FontRenderer
import net.minecraft.client.gui.Gui
import net.minecraft.client.gui.GuiTextField
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.resources.I18n
import net.minecraft.init.SoundEvents
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * 枪械工作台左侧的筛选列表（上游 GunPackList）：搜索框、按手持物品、全选、各枪包，超出时滚动。
 * [onChanged] 在任何条件变化后调用。
 */
@SideOnly(Side.CLIENT)
internal class GunPackFilterList(
    private val font: FontRenderer,
    private val onChanged: () -> Unit,
) {
    private class Pack(val name: String, var selected: Boolean)

    private val searchField = GuiTextField(0, font, 0, 0, SEARCH_WIDTH, BOX_SIZE).apply { maxStringLength = 64 }
    private val packs = LinkedHashMap<String, Pack>()
    private var left = 0
    private var top = 0
    private var scroll = 0f
    private var draggingScrollbar = false

    /** 只显示与手持物品匹配的配方 */
    var byHand: Boolean = false
        get() = field || handFilterLocked
        private set

    /** 附加内容：总是按手持物品筛选，不显示这个勾选框 */
    private val handFilterLocked: Boolean get() = Tweaks.isOn { alwaysFilterByHand }

    val searchText: String get() = searchField.text

    /** 选中的枪包；null 表示全部 */
    val selectedNamespaces: Set<String>?
        get() = if (allSelected) null else packs.filterValues(Pack::selected).keys

    private val allSelected: Boolean get() = packs.values.all(Pack::selected)

    fun setPosition(left: Int, top: Int) {
        this.left = left
        this.top = top
        scroll = scroll.coerceIn(0f, maxScroll)
    }

    /** 更新枪包列表，保留已有的勾选；新出现的枪包默认勾选 */
    fun setPacks(namesByNamespace: Map<String, String>) {
        val previous = packs.mapValues { it.value.selected }
        packs.clear()
        namesByNamespace.forEach { (namespace, name) -> packs[namespace] = Pack(name, previous[namespace] ?: true) }
    }

    fun setByHand(selected: Boolean) {
        byHand = selected
    }

    /** 清除全部条件，不触发 [onChanged] */
    fun clearFilters() {
        byHand = false
        packs.values.forEach { it.selected = true }
        searchField.text = ""
    }

    fun tick() = searchField.updateCursorCounter()

    fun unfocus() {
        searchField.isFocused = false
    }

    fun keyTyped(typedChar: Char, keyCode: Int): Boolean {
        val before = searchField.text
        if (!searchField.textboxKeyTyped(typedChar, keyCode)) {
            return false
        }
        if (searchField.text != before) {
            onChanged()
        }
        return true
    }

    fun contains(mouseX: Int, mouseY: Int): Boolean = mouseX in left until left + WIDTH && mouseY in top until top + HEIGHT

    fun mouseClicked(mouseX: Int, mouseY: Int, button: Int): Boolean {
        if (maxScroll > 0f && mouseX in scrollbarX until scrollbarX + SCROLLBAR_WIDTH && mouseY in top until top + HEIGHT) {
            draggingScrollbar = true
            return true
        }
        if (!contains(mouseX, mouseY)) {
            unfocus()
            return false
        }
        searchField.y = rowTop(0)
        searchField.mouseClicked(mouseX, mouseY, button)
        val row = Math.floorDiv(mouseY - rowTop(0), ROW_HEIGHT)
        if (button != 0 || row < 1 || row >= rowCount || mouseY >= rowTop(row) + BOX_SIZE || mouseX < left + ROW_INSET) {
            return true
        }
        when (row) {
            1 -> if (handFilterLocked) return true else byHand = !byHand
            2 -> {
                val select = !allSelected
                packs.values.forEach { it.selected = select }
            }
            else -> packs.values.elementAt(row - FIXED_ROWS).let { it.selected = !it.selected }
        }
        Minecraft.getMinecraft().soundHandler.playSound(PositionedSoundRecord.getMasterRecord(SoundEvents.UI_BUTTON_CLICK, 1.0f))
        onChanged()
        return true
    }

    fun mouseDragged(mouseY: Int) {
        if (draggingScrollbar) {
            val track = (HEIGHT - thumbHeight).coerceAtLeast(1)
            scroll = ((mouseY - top - thumbHeight / 2f) / track * maxScroll).coerceIn(0f, maxScroll)
        }
    }

    fun mouseReleased() {
        draggingScrollbar = false
    }

    /** 每格滚轮移动半行（1.20 AbstractSelectionList） */
    fun mouseScrolled(wheel: Int) {
        scroll = (scroll - Integer.signum(wheel) * ROW_HEIGHT / 2f).coerceIn(0f, maxScroll)
    }

    fun draw() {
        Gui.drawRect(left, top, left + WIDTH, top + HEIGHT, 0x80000000.toInt())
        GuiDrawing.scissor(left, top, WIDTH, HEIGHT) {
            searchField.x = left + ROW_INSET
            searchField.y = rowTop(0)
            TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(font, searchField.text) { searchField.drawTextBox() }
            if (searchField.text.isEmpty() && !searchField.isFocused) {
                val hint = I18n.format("gui.tacz.gun_smith_table.filter.search")
                TACZAsciiFontHelper.drawStringWithShadow(font, hint, (searchField.x + 4).toFloat(), (searchField.y + 1).toFloat(), TEXT_COLOR)
            }
            if (!handFilterLocked) {
                drawCheckbox(1, I18n.format("gui.tacz.gun_smith_table.filter.handgun"), byHand)
            }
            drawCheckbox(2, I18n.format("gui.tacz.gun_smith_table.filter.all"), allSelected)
            packs.values.forEachIndexed { index, pack -> drawCheckbox(index + FIXED_ROWS, pack.name, pack.selected) }
        }
        if (maxScroll > 0f) {
            val thumbTop = top + (scroll / maxScroll * (HEIGHT - thumbHeight)).toInt()
            Gui.drawRect(scrollbarX, thumbTop, scrollbarX + SCROLLBAR_WIDTH, thumbTop + thumbHeight, 0xFF808080.toInt())
            Gui.drawRect(scrollbarX, thumbTop, scrollbarX + SCROLLBAR_WIDTH - 1, thumbTop + thumbHeight - 1, 0xFFC0C0C0.toInt())
        }
    }

    /** 1.12 没有原版复选框贴图，按 1.20 的样子画一个 */
    private fun drawCheckbox(row: Int, label: String, checked: Boolean) {
        val x = left + ROW_INSET
        val y = rowTop(row)
        if (y + BOX_SIZE < top || y > top + HEIGHT) {
            return
        }
        // 上游复选框是 20x20 的图缩小一半，线条只有半个像素宽
        GlStateManager.pushMatrix()
        GlStateManager.translate(x.toFloat(), y.toFloat(), 0f)
        GlStateManager.scale(0.5f, 0.5f, 1f)
        Gui.drawRect(0, 0, BOX_SIZE * 2, BOX_SIZE * 2, 0xFF000000.toInt())
        Gui.drawRect(1, 1, BOX_SIZE * 2 - 1, BOX_SIZE * 2 - 1, 0xFF2C2C2C.toInt())
        if (checked) {
            CHECK_MARK.forEach { (row, start, end) -> Gui.drawRect(start, row, end, row + 1, 0xFFFFFFFF.toInt()) }
        }
        GlStateManager.popMatrix()
        TACZAsciiFontHelper.drawStringWithShadow(font, label, (x + 24).toFloat(), (y + 1).toFloat(), TEXT_COLOR)
    }

    private val rowCount: Int get() = FIXED_ROWS + packs.size
    private val maxScroll: Float get() = (rowCount * ROW_HEIGHT - (HEIGHT - 4)).coerceAtLeast(0).toFloat()
    private val thumbHeight: Int get() = (HEIGHT * HEIGHT / (rowCount * ROW_HEIGHT)).coerceIn(32, HEIGHT - 8)
    private val scrollbarX: Int get() = left + WIDTH - 2

    private fun rowTop(row: Int): Int = top + 4 - scroll.toInt() + row * ROW_HEIGHT

    private companion object {
        const val WIDTH: Int = 134
        const val HEIGHT: Int = 187
        const val ROW_HEIGHT: Int = 15
        const val ROW_INSET: Int = 4
        const val SEARCH_WIDTH: Int = 94
        const val BOX_SIZE: Int = 10
        const val SCROLLBAR_WIDTH: Int = 6

        /** 搜索框、按手持物品、全选 */
        const val FIXED_ROWS: Int = 3
        const val TEXT_COLOR: Int = 0xE0E0E0

        /** 对勾：行、起点、终点（半像素） */
        val CHECK_MARK: List<Triple<Int, Int, Int>> = listOf(
            Triple(7, 15, 17), Triple(8, 13, 16), Triple(9, 12, 14), Triple(10, 4, 5), Triple(10, 11, 13),
            Triple(11, 5, 7), Triple(11, 10, 12), Triple(12, 6, 8), Triple(12, 9, 11), Triple(13, 7, 10), Triple(14, 8, 10),
        )
    }
}
