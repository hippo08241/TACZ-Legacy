package com.tacz.legacy.client.gui

import com.tacz.legacy.client.foundation.TACZAsciiFontHelper
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.FontRenderer
import net.minecraft.client.gui.ScaledResolution
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.lwjgl.opengl.GL11
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** 1.12 缺少的界面绘制工具：裁剪区域与 1.20 的滚动文字 */
@SideOnly(Side.CLIENT)
internal object GuiDrawing {
    /** 只在给定的界面坐标区域内绘制（不支持嵌套） */
    inline fun scissor(x: Int, y: Int, width: Int, height: Int, action: () -> Unit) {
        val mc = Minecraft.getMinecraft()
        val scale = ScaledResolution(mc).scaleFactor
        GL11.glEnable(GL11.GL_SCISSOR_TEST)
        GL11.glScissor(x * scale, mc.displayHeight - (y + height) * scale, width * scale, height * scale)
        try {
            action()
        } finally {
            GL11.glDisable(GL11.GL_SCISSOR_TEST)
        }
    }

    /** 1.20 AbstractWidget.renderScrollingString：放得下时居中，放不下时来回滚动 */
    fun drawScrollingString(font: FontRenderer, text: String, minX: Int, minY: Int, maxX: Int, maxY: Int, color: Int) {
        val textWidth = TACZAsciiFontHelper.getStringWidth(font, text)
        val y = (minY + maxY - 9) / 2 + 1
        val overflow = textWidth - (maxX - minX)
        if (overflow <= 0) {
            TACZAsciiFontHelper.drawCenteredStringWithShadow(font, text, (minX + maxX) / 2, y, color)
            return
        }
        scissor(minX, minY, maxX - minX, maxY - minY) {
            val offset = scrollOffset(overflow, System.nanoTime() / 1.0e9)
            TACZAsciiFontHelper.drawStringWithShadow(font, text, (minX - offset.toInt()).toFloat(), y.toFloat(), color)
        }
    }

    internal fun scrollOffset(overflow: Int, seconds: Double): Double {
        val period = max(overflow * 0.5, 3.0)
        return (sin(PI / 2 * cos(PI * 2 * seconds / period)) / 2.0 + 0.5) * overflow
    }
}
