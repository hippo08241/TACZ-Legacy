package com.tacz.legacy.common.item

/**
 * 提示框排版，与 1.20.1 GuiGraphics.renderTooltipInternal + DefaultTooltipPositioner 相同：
 * 每行高 10 像素，标题行后多空 2 像素；[TooltipMarkers] 标记的行按上游 Client*Tooltip 的高度与空白排列。
 */
internal class TooltipLayout private constructor(
    internal val lines: List<Line>,
    internal val width: Int,
    /** 标记行（上游 TooltipComponent）自身的宽度，蓝色横条按它画 */
    internal val componentWidth: Int,
    internal val height: Int,
) {
    /** [y] 是相对提示框内容顶部的文字位置 */
    internal class Line(internal val kind: TooltipLineKind?, internal val text: String, internal val y: Int)

    internal companion object {
        internal const val GRID_COLUMNS: Int = 16
        internal const val GRID_CELL_WIDTH: Int = 16
        internal const val GRID_ROW_HEIGHT: Int = 18

        internal fun of(lines: List<String>, gridCount: Int, textWidth: (String) -> Int): TooltipLayout {
            var width = 0
            var componentWidth = 0
            var y = 0
            var height = 0
            val placed = lines.mapIndexed { index, line ->
                val marked = TooltipMarkers.parse(line)
                val kind = marked?.kind
                val text = marked?.text ?: line
                val lineWidth = when (kind) {
                    null -> textWidth(text)
                    TooltipLineKind.GUN_GRID -> if (gridCount >= GRID_COLUMNS) 260 else gridCount * GRID_CELL_WIDTH + 4
                    else -> textWidth(text) + kind.extraWidth
                }
                width = maxOf(width, lineWidth)
                if (kind != null) {
                    componentWidth = maxOf(componentWidth, lineWidth)
                }
                val gap = marked?.gap ?: 0
                val lineHeight = if (kind == TooltipLineKind.GUN_GRID) gridHeight(gridCount) else kind?.height ?: 10
                val result = Line(kind, text, y + gap)
                y += gap + lineHeight + if (index == 0) 2 else 0
                height += gap + lineHeight
                result
            }
            return TooltipLayout(placed, width, componentWidth, if (lines.size == 1) height - 2 else height)
        }

        /** 上游 (showGuns.size() - 1) / 16 * 18，加上网格到枪包名之间的 22 像素 */
        internal fun gridHeight(count: Int): Int = (count - 1).coerceAtLeast(0) / GRID_COLUMNS * GRID_ROW_HEIGHT + 22

        /** 上游只有普通文字行会折行：宽度放不下时返回折行宽度，否则为 null（Forge gatherTooltipComponents） */
        internal fun wrapWidth(plainWidth: Int, mouseX: Int, screenWidth: Int): Int? = when {
            mouseX + 12 + plainWidth + 4 <= screenWidth -> null
            mouseX - 16 - plainWidth >= 4 -> null
            mouseX > screenWidth / 2 -> mouseX - 12 - 8
            else -> screenWidth - 16 - mouseX
        }

        internal fun left(mouseX: Int, width: Int, screenWidth: Int): Int {
            val x = mouseX + 12
            return if (x + width > screenWidth) maxOf(x - 24 - width, 4) else x
        }

        internal fun top(mouseY: Int, height: Int, screenHeight: Int): Int {
            val y = mouseY - 12
            return when {
                y + height + 3 > screenHeight -> screenHeight - height - 3
                // 上游没有这个限制，贴着屏幕上边缘时标题会被切掉；保留 1.12 的处理
                y < 4 && height + 7 <= screenHeight -> 4
                else -> y
            }
        }
    }
}
