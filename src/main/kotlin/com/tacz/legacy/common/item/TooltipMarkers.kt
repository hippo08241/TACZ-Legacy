package com.tacz.legacy.common.item

import net.minecraft.util.text.TextFormatting

/**
 * 上游 TooltipComponent 里的一种行：颜色、缩进与宽度和上游各 Client*Tooltip 的绘制代码相同。
 * [fallback] 是没有经过 TooltipRenderer 绘制时（例如别的模组自己画提示框）使用的格式色。
 */
internal enum class TooltipLineKind(
    internal val color: Int,
    internal val fallback: TextFormatting,
    internal val indent: Int = 0,
    /** 计算宽度时在文字之外多算的像素 */
    internal val extraWidth: Int = 0,
    internal val height: Int = 10,
    internal val shadow: Boolean = false,
    /** 左侧画弹药图标时，图标相对文字的纵向偏移；null 表示没有图标 */
    internal val iconOffset: Int? = null,
) {
    /** 描述 */
    DESCRIPTION(0xAAAAAA, TextFormatting.GRAY),
    /** 枪械提示：弹药名、弹药数 */
    GUN_AMMO_NAME(0xFFAA00, TextFormatting.GOLD, indent = 20, extraWidth = 22, iconOffset = 0),
    GUN_AMMO_COUNT(0x777777, TextFormatting.DARK_GRAY, indent = 20, extraWidth = 22),
    /** 枪械提示：等级、类型、伤害 */
    GUN_STAT(0x777777, TextFormatting.DARK_GRAY),
    GOLD(0xFFAA00, TextFormatting.GOLD),
    /** 自带格式码的文字 */
    FORMATTED(0xFFFFFF, TextFormatting.WHITE),
    /** 弹药盒与弹药储存箱：弹药名、数量（每种弹药共 28 像素高） */
    BOX_AMMO_NAME(0xFFAA00, TextFormatting.GOLD, indent = 20, extraWidth = 22, iconOffset = 1),
    BOX_AMMO_COUNT(0x666666, TextFormatting.DARK_GRAY, indent = 20, extraWidth = 22, height = 13),
    BOX_HIDDEN_COUNT(0x9E9E9E, TextFormatting.GRAY, extraWidth = 22),
    /** 配件提示：按真实 RGB 显示的激光颜色 */
    LASER_COLOR(0xFFFFFF, TextFormatting.WHITE),
    /** 配件提示：“按 Shift 查看” */
    SHIFT_HINT(0x9E9E9E, TextFormatting.GRAY, extraWidth = 4),
    /** 配件提示：蓝色横条标题与枪械图标网格 */
    SUPPORT_HEADER(0xE3F2FD, TextFormatting.WHITE, indent = 2, extraWidth = 4, shadow = true),
    GUN_GRID(0xFFFFFF, TextFormatting.WHITE),
    /** 配件与工作台提示：枪包名 */
    PACK_NAME(0xFFFFFF, TextFormatting.WHITE, extraWidth = 4),
}

/**
 * 上游的物品提示是 TooltipComponent，可以自由排版；1.12 只有文字行。
 * 这里在行首放一段不可见的格式码，记录这一行的种类与上方空白，客户端的 TooltipRenderer 据此还原上游的排版。
 * 标记只由格式码组成（重置 → 乱码 → 重置 → 种类 → 空白 → 重置），中间没有字符，所以不会显示出来。
 */
internal object TooltipMarkers {
    private const val PREFIX: String = "\u00a7r\u00a7k\u00a7r"
    private const val CODES: String = "0123456789abcdef"

    internal class Marked(internal val kind: TooltipLineKind, internal val gap: Int, internal val text: String)

    /** @param gap 这一行上方的空白像素（0–15） */
    internal fun line(kind: TooltipLineKind, text: String, gap: Int = 0): String =
        "$PREFIX\u00a7${CODES[kind.ordinal]}\u00a7${CODES[gap]}\u00a7r${kind.fallback}$text"

    internal fun parse(line: String): Marked? {
        val index = line.indexOf(PREFIX)
        if (index < 0) {
            return null
        }
        val codes = index + PREFIX.length
        val kind = line.getOrNull(codes + 1)?.let(CODES::indexOf)?.let(TooltipLineKind.values()::getOrNull) ?: return null
        val gap = line.getOrNull(codes + 3)?.let(CODES::indexOf)?.takeIf { it >= 0 } ?: return null
        return Marked(kind, gap, line.substring(codes + 6).removePrefix(kind.fallback.toString()))
    }

    internal fun kindOf(line: String): TooltipLineKind? = parse(line)?.kind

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

    /** 最接近的格式色，供没有经过 TooltipRenderer 绘制时使用 */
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
