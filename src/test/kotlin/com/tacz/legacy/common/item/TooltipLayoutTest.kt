package com.tacz.legacy.common.item

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 期望值取自上游 Client*Tooltip 的 getHeight / renderText 与 1.20.1 的提示框排版。 */
class TooltipLayoutTest {
    private fun layout(vararg lines: String, guns: Int = 0) =
        TooltipLayout.of(lines.toList(), guns) { text -> text.replace(Regex("§."), "").length * 6 }

    private fun line(kind: TooltipLineKind, text: String = "x", gap: Int = 0) = TooltipMarkers.line(kind, text, gap)

    @Test
    fun `plain lines keep the vanilla layout`() {
        assertEquals(8, layout("title").height)
        val two = layout("title", "abc")
        assertEquals(20, two.height)
        assertEquals(listOf(0, 12), two.lines.map { it.y })
        assertEquals(30, two.width)
    }

    @Test
    fun `gun sections are separated like upstream`() {
        val lines = layout(
            "title",
            line(TooltipLineKind.DESCRIPTION, gap = 2),
            line(TooltipLineKind.GUN_AMMO_NAME, "ammo", gap = 4),
            line(TooltipLineKind.GUN_AMMO_COUNT),
            line(TooltipLineKind.GUN_STAT, gap = 4),
            line(TooltipLineKind.GUN_STAT),
            line(TooltipLineKind.GUN_STAT),
            line(TooltipLineKind.GOLD, gap = 4),
            line(TooltipLineKind.GOLD),
            line(TooltipLineKind.FORMATTED),
            line(TooltipLineKind.FORMATTED, gap = 4),
            line(TooltipLineKind.FORMATTED, gap = 4),
        )
        // 描述 12 + 弹药 24 + 基础 34 + 额外伤害 34 + 改装提示 14 + 枪包名 14
        assertEquals(10 + 132, lines.height)
        assertEquals(12 + 12 + 4, lines.lines[2].y)
        // 弹药名右移 20 像素，宽度多算 22
        assertEquals(4 * 6 + 22, lines.width)
    }

    @Test
    fun `attachment and block tooltips have upstream heights`() {
        val attachment = layout(
            "title",
            line(TooltipLineKind.GOLD),
            line(TooltipLineKind.SHIFT_HINT, gap = 5),
            line(TooltipLineKind.PACK_NAME, gap = 3),
        )
        assertEquals(10 + 1 * 10 + 28, attachment.height)
        assertEquals(listOf(0, 12, 27, 40), attachment.lines.map { it.y })

        val block = layout("title", line(TooltipLineKind.DESCRIPTION), line(TooltipLineKind.PACK_NAME, gap = 6))
        assertEquals(10 + 1 * 10 + 16, block.height)
    }

    @Test
    fun `support gun grid grows by eighteen pixels per row`() {
        fun shown(guns: Int) = layout(
            "title",
            line(TooltipLineKind.GOLD),
            line(TooltipLineKind.SUPPORT_HEADER, gap = 5),
            line(TooltipLineKind.GUN_GRID, "", gap = 3),
            line(TooltipLineKind.PACK_NAME),
            guns = guns,
        )
        // 上游 (数量 - 1) / 16 * 18 + 50 + 行数 * 10
        assertEquals(10 + 60, shown(16).height)
        assertEquals(10 + 78, shown(17).height)
        assertEquals(3 * 16 + 4, shown(3).componentWidth)
        assertEquals(260, shown(16).componentWidth)
        assertEquals(12 + 10 + 18, shown(3).lines[3].y)
    }

    @Test
    fun `ammo box entries are twenty eight pixels tall`() {
        val box = layout(
            "title",
            line(TooltipLineKind.BOX_AMMO_NAME, gap = 4),
            line(TooltipLineKind.BOX_AMMO_COUNT, gap = 1),
            line(TooltipLineKind.BOX_AMMO_NAME, gap = 4),
            line(TooltipLineKind.BOX_AMMO_COUNT, gap = 1),
            line(TooltipLineKind.BOX_HIDDEN_COUNT),
            "usage",
        )
        assertEquals(10 + 2 * 28 + 10 + 10, box.height)
        assertEquals(listOf(0, 16, 27, 44, 55, 68, 78), box.lines.map { it.y })
    }

    @Test
    fun `tooltip position follows the 1_20 positioner`() {
        assertEquals(32, TooltipLayout.left(20, 100, 427))
        // 右边放不下：移到鼠标左侧，最多贴到 4
        assertEquals(400 + 12 - 24 - 100, TooltipLayout.left(400, 100, 427))
        assertEquals(4, TooltipLayout.left(240, 300, 427))
        assertEquals(88, TooltipLayout.top(100, 50, 240))
        assertEquals(240 - 50 - 3, TooltipLayout.top(220, 50, 240))
        assertEquals(4, TooltipLayout.top(5, 50, 240))
    }

    @Test
    fun `only text that fits on neither side is wrapped`() {
        assertNull(TooltipLayout.wrapWidth(100, 20, 427))
        assertNull(TooltipLayout.wrapWidth(100, 400, 427))
        assertEquals(240 - 20, TooltipLayout.wrapWidth(300, 240, 427))
        assertEquals(427 - 16 - 100, TooltipLayout.wrapWidth(400, 100, 427))
    }
}
