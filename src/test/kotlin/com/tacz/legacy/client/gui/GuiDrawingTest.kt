package com.tacz.legacy.client.gui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuiDrawingTest {
    /** 1.20 renderScrollingString：周期 max(超出宽度 / 2, 3) 秒，在两端之间往返 */
    @Test
    fun `long text scrolls between both ends`() {
        assertEquals(4.0, GuiDrawing.scrollOffset(4, 0.0), 1e-9)
        assertEquals(0.0, GuiDrawing.scrollOffset(4, 1.5), 1e-9)
        assertEquals(4.0, GuiDrawing.scrollOffset(4, 3.0), 1e-9)
        assertEquals(0.0, GuiDrawing.scrollOffset(40, 10.0), 1e-9)
        assertTrue((0..100).all { GuiDrawing.scrollOffset(40, it * 0.37) in 0.0..40.0 })
    }
}
