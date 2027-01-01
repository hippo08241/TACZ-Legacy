package com.tacz.legacy.integration.terrain

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.mixin.minecraft.client.ActiveRenderInfoAccessor
import net.minecraft.client.renderer.GlStateManager
import net.minecraftforge.fml.common.Loader
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import java.lang.reflect.Method
import java.nio.FloatBuffer

/**
 * 替换了地形渲染的模组不用 OpenGL 当前的矩阵，而是用每帧开头记下的。
 * 一帧里用另一个投影矩阵再画一次地形时，要让它们也换成新的，画完再换回来。
 *
 * - Celeritas 等 Embeddium 系：每画一层都读取原版 ActiveRenderInfo 里缓存的矩阵。
 * - Nothirium：读取 RenderLib 在 setupTerrain 时记下的矩阵，重新记一次用它公开的 RenderUtil.updateCamera。
 */
internal object TerrainCameraCompat {
    private val saved: FloatBuffer = BufferUtils.createFloatBuffer(16)
    private var active: Boolean = false

    private val updateRenderLibCamera: Method? by lazy {
        if (!Loader.isModLoaded("renderlib")) {
            return@lazy null
        }
        try {
            Class.forName("meldexun.renderlib.util.RenderUtil").getMethod("updateCamera")
        } catch (exception: ReflectiveOperationException) {
            TACZLegacy.logger.warn("This RenderLib version is not known, the ground in scope lenses may not be magnified", exception)
            null
        }
    }

    /** 当前的 OpenGL 矩阵从现在起也用于地形 */
    fun use() {
        val projection = ActiveRenderInfoAccessor.`tacz$getProjection`()
        copy(projection, saved)
        active = true
        projection.clear()
        GlStateManager.getFloat(GL11.GL_PROJECTION_MATRIX, projection)
        updateRenderLibCamera?.invoke(null)
    }

    /** 在 OpenGL 的矩阵恢复成主画面的之后调用 */
    fun restore() {
        if (!active) {
            return
        }
        active = false
        copy(saved, ActiveRenderInfoAccessor.`tacz$getProjection`())
        updateRenderLibCamera?.invoke(null)
    }

    private fun copy(from: FloatBuffer, to: FloatBuffer) {
        for (i in 0 until 16) {
            to.put(i, from.get(i))
        }
    }
}
