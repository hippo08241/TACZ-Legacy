package com.tacz.legacy.common.item

import net.minecraft.util.text.TextFormatting

/**
 * 上游的物品提示是 TooltipComponent，能在文字之间画图标；1.12 只有文字行。
 * 这里在需要补画的行首放一段不可见的格式码作为标记，客户端在 RenderTooltipEvent 里按标记找到行的位置再补画。
 * 标记本身只由格式码组成（重置 → 乱码 → 重置 → 种类码 → 重置），中间没有字符，所以不会显示出来。
 */
internal object TooltipMarkers {
    private const val PREFIX: String = "\u00a7r\u00a7k\u00a7r"

    /** 行左侧画弹药图标（总高约两行）。 */
    internal const val AMMO_ICON: Char = '1'

    /** 背景画蓝色横条，文字按上游颜色重画（“支持的枪械：”）。 */
    internal const val SUPPORT_HEADER: Char = '2'

    /** 从这一行开始画可用枪械的图标网格。 */
    internal const val GUN_GRID: Char = '3'

    /** 这一行的文字按真实 RGB 颜色重画（激光颜色）；事件没跑时退回到最接近的格式色。 */
    internal const val COLORED_TEXT: Char = '4'

    internal fun mark(kind: Char): String = "$PREFIX\u00a7$kind\u00a7r"

    internal fun kindOf(line: String): Char? {
        val index = line.indexOf(PREFIX)
        if (index < 0) {
            return null
        }
        return line.getOrNull(index + PREFIX.length + 1)
    }

    /** 每行网格的图标数量与行距，与上游 ClientAttachmentItemTooltip 相同。 */
    internal const val GRID_COLUMNS: Int = 16
    internal const val GRID_ROW_HEIGHT: Int = 18

    /** 1.12 一行文字 10 像素，网格每行占用两行文字的高度。 */
    internal const val GRID_TEXT_LINES_PER_ROW: Int = 2

    internal fun gridRows(count: Int): Int = (count - 1).coerceAtLeast(0) / GRID_COLUMNS + 1

    internal fun gridWidth(count: Int): Int = if (count > 15) 260 else count * 16 + 4

    private val PALETTE: List<Pair<TextFormatting, Int>> = listOf(
        TextFormatting.BLACK to 0x000000,
        TextFormatting.DARK_BLUE to 0x0000AA,
        TextFormatting.DARK_GREEN to 0x00AA00,
        TextFormatting.DARK_AQUA to 0x00AAAA,
        TextFormatting.DARK_RED to 0xAA0000,
        TextFormatting.DARK_PURPLE to 0xAA00AA,
        TextFormatting.GOLD to 0xFFAA00,
        TextFormatting.GRAY to 0xAAAAAA,
        TextFormatting.DARK_GRAY to 0x555555,
        TextFormatting.BLUE to 0x5555FF,
        TextFormatting.GREEN to 0x55FF55,
        TextFormatting.AQUA to 0x55FFFF,
        TextFormatting.RED to 0xFF5555,
        TextFormatting.LIGHT_PURPLE to 0xFF55FF,
        TextFormatting.YELLOW to 0xFFFF55,
        TextFormatting.WHITE to 0xFFFFFF,
    )

    internal fun nearestFormatting(rgb: Int): TextFormatting {
        val r = rgb shr 16 and 0xFF
        val g = rgb shr 8 and 0xFF
        val b = rgb and 0xFF
        return PALETTE.minByOrNull { (_, color) ->
            val dr = (color shr 16 and 0xFF) - r
            val dg = (color shr 8 and 0xFF) - g
            val db = (color and 0xFF) - b
            dr * dr + dg * dg + db * db
        }?.first ?: TextFormatting.WHITE
    }
}
