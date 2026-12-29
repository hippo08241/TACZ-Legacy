package com.tacz.legacy.client.renderer

import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraftforge.client.event.GuiScreenEvent.DrawScreenEvent
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11

/**
 * 第一人称以外的枪和配件用高模还是低模（上游 RenderDistance）：
 * 正在绘制界面时用高模；其余按 GunLodRenderDistance 设置，该距离以内用高模，0 表示总是低模。
 */
@SideOnly(Side.CLIENT)
internal object RenderDistance {
    private val modelView = BufferUtils.createFloatBuffer(16)
    private var screenDepth: Int = 0

    /** 正在用低模绘制整把枪：装在枪上的配件也跟着用低模 */
    @JvmStatic
    var isLowPolyPass: Boolean = false
        private set

    /** 按当前模型视图矩阵的位置判断 */
    internal fun useLowPoly(): Boolean {
        if (screenDepth > 0) {
            return false
        }
        val distance = LegacyConfigManager.client.gunLodRenderDistance.toFloat()
        if (distance <= 0) {
            return true
        }
        modelView.clear()
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, modelView)
        val x = modelView.get(12)
        val y = modelView.get(13)
        val z = modelView.get(14)
        return x * x + y * y + z * z >= distance * distance
    }

    internal inline fun withLowPolyPass(lowPoly: Boolean, action: () -> Unit) {
        val previous = isLowPolyPass
        isLowPolyPass = lowPoly
        try {
            action()
        } finally {
            isLowPolyPass = previous
        }
    }

    // 世界先于界面绘制，所以只有界面自己绘制期间才算；Pre 被取消时 Forge 也会发出 Post
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    internal fun beforeScreen(@Suppress("UNUSED_PARAMETER") event: DrawScreenEvent.Pre) {
        screenDepth++
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    internal fun afterScreen(@Suppress("UNUSED_PARAMETER") event: DrawScreenEvent.Post) {
        if (screenDepth > 0) screenDepth--
    }
}
