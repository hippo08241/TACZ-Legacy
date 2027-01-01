package com.tacz.legacy.addon.scope.client

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.gameplay.ClientAimingProgress
import com.tacz.legacy.client.particle.ParticleRenderer
import com.tacz.legacy.client.renderer.scope.ScopeThermalRenderer
import com.tacz.legacy.client.util.SceneFramebuffer
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.integration.terrain.TerrainCameraCompat
import com.tacz.legacy.mixin.minecraft.client.EntityRendererAccessor
import com.tacz.legacy.mixin.minecraft.client.MinecraftInvoker
import com.tacz.legacy.mixin.minecraft.client.RenderGlobalAccessor
import com.tacz.legacy.mixin.minecraft.client.RenderInformationAccessor
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.OpenGlHelper
import net.minecraft.client.renderer.RenderGlobal
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.client.renderer.culling.ClippingHelperImpl
import net.minecraft.client.renderer.culling.Frustum
import net.minecraft.client.renderer.texture.TextureMap
import net.minecraft.client.shader.Framebuffer
import net.minecraft.util.BlockRenderLayer
import net.minecraft.util.math.MathHelper
import net.minecraftforge.client.ForgeHooksClient
import net.minecraftforge.client.event.RenderWorldLastEvent
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL13
import org.lwjgl.util.glu.Project
import java.nio.IntBuffer
import kotlin.math.atan

/**
 * 镜片里的画面。
 *
 * 主画面的世界画完、手还没画时，用同一个视图矩阵和更窄的视野把世界再画一遍到自己的帧缓冲，画瞄具时贴进镜片。
 * 镜片里看到的范围总在主画面的视野之内，所以直接使用主画面已经算好的可见区块，不再运行一次 setupTerrain；
 * 也不调用 renderWorldPass，不会让其他模组的世界渲染事件在一帧里触发两次。
 */
internal object ScopePipRenderer {
    /** 瞄准进度低于这个值时镜片还很小，不画（上游相同） */
    private const val MIN_AIMING_PROGRESS: Float = 0.2f

    /** 还不知道镜片大小时使用的直径（占屏幕高度的比例，上游相同） */
    private const val DEFAULT_LENS_DIAMETER: Float = 0.38f

    /** 画面比镜片大一点：镜片在两帧之间变大、边缘畸变取样时不会露出边界 */
    private const val MARGIN: Float = 1.1f
    private const val NEAR: Float = 0.05f

    private val VIEWPORT: IntBuffer = BufferUtils.createIntBuffer(16)

    private var target: Framebuffer? = null

    /** 这一帧可以使用的画面所覆盖的半径（占屏幕高度的比例）；0 表示没有画面 */
    private var coveredRadius: Float = 0f
    private var lensRadius: Float = 0f
    private var frame: Int = 0
    private var failed: Boolean = false

    /** 本帧主画面的发光描边已经盖好 */
    private var outlinesPlaced: Boolean = false

    /** 正在画镜片里的世界 */
    @JvmStatic
    var isRendering: Boolean = false
        private set

    /** 本帧镜片里有放大的画面 */
    @JvmStatic
    val isReady: Boolean
        get() = coveredRadius > 0f

    /** 在热成像遮罩（默认优先级）之前决定这一帧是否使用镜片画面 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    fun onRenderWorldLast(event: RenderWorldLastEvent) {
        if (isRendering) {
            return
        }
        val mc = Minecraft.getMinecraft()
        val player = mc.player
        val optic = if (failed || player == null || ClientAimingProgress.get(player, event.partialTicks) < MIN_AIMING_PROGRESS) null else ScopePip.opticOf(player.heldItemMainhand)
        if (optic == null || !SceneFramebuffer.isMainBound()) {
            coveredRadius = 0f
            lensRadius = 0f
            return
        }
        placeOutlines(mc)
        if (isReady && ++frame % LegacyConfigManager.addons.scope.updateInterval != 0) {
            return
        }
        try {
            render(mc, event.partialTicks, ScopePip.magnification(optic))
        } catch (exception: RuntimeException) {
            failed = true
            coveredRadius = 0f
            TACZLegacy.logger.error("Could not draw the picture in the scope, magnifying the whole screen instead", exception)
        }
    }

    /** 主画面的发光描边要在镜片之前盖上，否则会盖在放大的画面上；之后描边的帧缓冲也可以给镜片使用 */
    private fun placeOutlines(mc: Minecraft) {
        outlinesPlaced = false
        keepingMatrices { mc.renderGlobal.renderEntityOutlineFramebuffer() }
        outlinesPlaced = true
        restoreWorldEndState()
    }

    /** 原版要盖发光描边时调用（RenderGlobalMixin）；返回 true 表示本帧已经盖过 */
    @JvmStatic
    fun takeOutlinesPlaced(): Boolean = outlinesPlaced.also { outlinesPlaced = false }

    private inline fun keepingMatrices(draw: () -> Unit) {
        GlStateManager.matrixMode(GL11.GL_PROJECTION)
        GlStateManager.pushMatrix()
        GlStateManager.matrixMode(GL11.GL_MODELVIEW)
        GlStateManager.pushMatrix()
        try {
            draw()
        } finally {
            GlStateManager.matrixMode(GL11.GL_PROJECTION)
            GlStateManager.popMatrix()
            GlStateManager.matrixMode(GL11.GL_MODELVIEW)
            GlStateManager.popMatrix()
        }
    }

    private fun render(mc: Minecraft, partialTicks: Float, magnification: Float) {
        val size = LegacyConfigManager.addons.scope.resolution.coerceAtMost(Minecraft.getGLMaximumTextureSize())
        val radius = (if (lensRadius > 0.02f) lensRadius else DEFAULT_LENS_DIAMETER / 2) * MARGIN
        val framebuffer = target(size)
        val main = mc.framebuffer
        val fov = Math.toDegrees(2 * atan((radius / magnification).toDouble())).toFloat()
        val far = mc.gameSettings.renderDistanceChunks * 16f

        mc.profiler.endStartSection("tacz_scope")
        VIEWPORT.clear()
        GL11.glGetInteger(GL11.GL_VIEWPORT, VIEWPORT)
        isRendering = true
        // 世界渲染途中重新绑定 mc.getFramebuffer() 的代码也会回到这里
        (mc as MinecraftInvoker).`tacz$setFramebuffer`(framebuffer)
        try {
            keepingMatrices {
                framebuffer.bindFramebuffer(true)
                GlStateManager.colorMask(true, true, true, true)
                GlStateManager.depthMask(true)
                // 与主画面一样用雾的颜色清除；画发光描边会改掉清除颜色
                val fog = mc.entityRenderer as EntityRendererAccessor
                GlStateManager.clearColor(fog.`tacz$getFogRed`(), fog.`tacz$getFogGreen`(), fog.`tacz$getFogBlue`(), 0f)
                GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT or GL11.GL_DEPTH_BUFFER_BIT)
                WorldPass(mc, partialTicks, fov, far).draw()
                ScopeThermalRenderer.renderLensMask(partialTicks, size)
                lensOutlines(mc.renderGlobal as RenderGlobalAccessor, size)
            }
            coveredRadius = radius
        } finally {
            isRendering = false
            (mc as MinecraftInvoker).`tacz$setFramebuffer`(main)
            main.bindFramebuffer(false)
            GlStateManager.viewport(VIEWPORT.get(0), VIEWPORT.get(1), VIEWPORT.get(2), VIEWPORT.get(3))
            restoreWorldEndState()
            TerrainCameraCompat.restore()
            // 裁剪平面是全局缓存的，换回主画面的
            ClippingHelperImpl.getInstance()
            mc.profiler.endStartSection("forge_render_last")
        }
    }

    /** 画镜片里的实体时，原版把它们的描边画在屏幕大小的帧缓冲里，这里拉伸到镜片画面上 */
    private fun lensOutlines(world: RenderGlobalAccessor, size: Int) {
        val outlines = world.`tacz$getOutlineFramebuffer`()
        if (outlines == null || !world.`tacz$hasOutlines`()) {
            return
        }
        target?.bindFramebuffer(true)
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ZERO, GL11.GL_ONE)
        outlines.framebufferRenderExt(size, size, false)
        GlStateManager.disableBlend()
    }

    /** 世界渲染途中重新绑定时总是一起恢复视口：画描边会把视口换成屏幕的大小 */
    private class LensFramebuffer(size: Int) : Framebuffer(size, size, true) {
        override fun bindFramebuffer(viewport: Boolean): Unit = super.bindFramebuffer(true)
    }

    private fun target(size: Int): Framebuffer {
        target?.let {
            if (it.framebufferWidth == size) return it
            it.deleteFramebuffer()
        }
        return LensFramebuffer(size).also {
            it.setFramebufferFilter(GL11.GL_LINEAR)
            target = it
        }
    }

    /** 原版在 RenderWorldLastEvent 之前的状态 */
    private fun restoreWorldEndState() {
        GlStateManager.shadeModel(GL11.GL_FLAT)
        GlStateManager.depthMask(true)
        GlStateManager.enableDepth()
        GlStateManager.enableCull()
        GlStateManager.enableAlpha()
        GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f)
        GlStateManager.disableBlend()
        GlStateManager.disableFog()
        GlStateManager.disableLighting()
        GlStateManager.color(1f, 1f, 1f, 1f)
    }

    /** 与 EntityRenderer#renderWorldPass 的顺序相同，去掉区块更新、方块选框、手和事件 */
    private class WorldPass(private val mc: Minecraft, private val partialTicks: Float, private val fov: Float, private val far: Float) {
        private val world: RenderGlobal = mc.renderGlobal
        private val renderer = mc.entityRenderer as EntityRendererAccessor
        private val entity = mc.renderViewEntity!!
        private val config = LegacyConfigManager.addons.scope
        private val cameraX = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks
        private val cameraY = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks
        private val cameraZ = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks

        fun draw() {
            restoreWorldEndState()
            if (mc.gameSettings.renderDistanceChunks >= 4) {
                renderer.`tacz$setupFog`(-1, partialTicks)
                projection(far * 2f)
                world.renderSky(partialTicks, PASS)
            }
            projection(far * MathHelper.SQRT_2)
            TerrainCameraCompat.use()
            val frustum = Frustum(ClippingHelperImpl.getInstance())
            frustum.setPosition(cameraX, cameraY, cameraZ)
            fog()
            GlStateManager.shadeModel(GL11.GL_SMOOTH)
            val belowClouds = entity.posY + entity.eyeHeight < CLOUD_HEIGHT
            if (belowClouds) {
                clouds()
            }
            withVisibleChunks(frustum) {
                terrain()
                entities(frustum, 0)
                blockDamage()
                particles()
                weather()
                translucent()
                entities(frustum, 1)
                GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO)
            }
            ForgeHooksClient.setRenderPass(-1)
            restoreWorldEndState()
            if (!belowClouds) {
                clouds()
            }
            if (config.particles) {
                ParticleRenderer.renderWorld(partialTicks)
            }
        }

        private fun projection(far: Float) {
            GlStateManager.matrixMode(GL11.GL_PROJECTION)
            GlStateManager.loadIdentity()
            Project.gluPerspective(fov, 1f, NEAR, far)
            GlStateManager.matrixMode(GL11.GL_MODELVIEW)
        }

        private fun fog(): Unit = renderer.`tacz$setupFog`(0, partialTicks)

        /** 主画面的可见区块里只留下镜片能看到的。替换了地形渲染的模组自己保存列表，那时这里是空的，由它们全部画出 */
        private inline fun withVisibleChunks(frustum: Frustum, draw: () -> Unit) {
            val accessor = world as RenderGlobalAccessor
            val all = accessor.`tacz$getRenderInfos`()
            accessor.`tacz$setRenderInfos`(all.filterTo(ArrayList(all.size)) { frustum.isBoundingBoxInFrustum((it as RenderInformationAccessor).`tacz$getRenderChunk`().boundingBox) })
            try {
                draw()
            } finally {
                accessor.`tacz$setRenderInfos`(all)
            }
        }

        private fun terrain() {
            val blocks = mc.textureManager.also { it.bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE) }.getTexture(TextureMap.LOCATION_BLOCKS_TEXTURE)
            RenderHelper.disableStandardItemLighting()
            GlStateManager.pushMatrix()
            GlStateManager.disableAlpha()
            world.renderBlockLayer(BlockRenderLayer.SOLID, partialTicks.toDouble(), PASS, entity)
            GlStateManager.enableAlpha()
            blocks.setBlurMipmap(false, mc.gameSettings.mipmapLevels > 0)
            world.renderBlockLayer(BlockRenderLayer.CUTOUT_MIPPED, partialTicks.toDouble(), PASS, entity)
            blocks.restoreLastBlurMipmap()
            blocks.setBlurMipmap(false, false)
            world.renderBlockLayer(BlockRenderLayer.CUTOUT, partialTicks.toDouble(), PASS, entity)
            blocks.restoreLastBlurMipmap()
            GlStateManager.shadeModel(GL11.GL_FLAT)
            GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f)
            GlStateManager.popMatrix()
        }

        private fun entities(frustum: Frustum, pass: Int) {
            GlStateManager.pushMatrix()
            RenderHelper.enableStandardItemLighting()
            ForgeHooksClient.setRenderPass(pass)
            world.renderEntities(entity, frustum, partialTicks)
            RenderHelper.disableStandardItemLighting()
            mc.entityRenderer.disableLightmap()
            GlStateManager.matrixMode(GL11.GL_MODELVIEW)
            GlStateManager.popMatrix()
        }

        private fun blockDamage() {
            GlStateManager.enableBlend()
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE, GL11.GL_ZERO)
            val blocks = mc.textureManager.getTexture(TextureMap.LOCATION_BLOCKS_TEXTURE)
            blocks.setBlurMipmap(false, false)
            val tessellator = net.minecraft.client.renderer.Tessellator.getInstance()
            world.drawBlockDamageTexture(tessellator, tessellator.buffer, entity, partialTicks)
            blocks.restoreLastBlurMipmap()
            GlStateManager.disableBlend()
        }

        private fun particles() {
            if (!config.particles) {
                return
            }
            mc.entityRenderer.enableLightmap()
            mc.effectRenderer.renderLitParticles(entity, partialTicks)
            RenderHelper.disableStandardItemLighting()
            fog()
            mc.effectRenderer.renderParticles(entity, partialTicks)
            mc.entityRenderer.disableLightmap()
        }

        private fun weather() {
            GlStateManager.depthMask(false)
            GlStateManager.enableCull()
            if (config.weather) {
                renderer.`tacz$renderRainSnow`(partialTicks)
            }
            GlStateManager.depthMask(true)
            world.renderWorldBorder(entity, partialTicks)
            GlStateManager.disableBlend()
            GlStateManager.enableCull()
        }

        private fun translucent() {
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO)
            GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f)
            fog()
            GlStateManager.enableBlend()
            GlStateManager.depthMask(false)
            mc.textureManager.bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE)
            GlStateManager.shadeModel(GL11.GL_SMOOTH)
            world.renderBlockLayer(BlockRenderLayer.TRANSLUCENT, partialTicks.toDouble(), PASS, entity)
        }

        private fun clouds() {
            if (!config.weather || mc.gameSettings.shouldRenderClouds() == 0) {
                return
            }
            projection(far * 4f)
            GlStateManager.pushMatrix()
            fog()
            world.renderClouds(partialTicks, PASS, cameraX, cameraY, cameraZ)
            GlStateManager.disableFog()
            GlStateManager.popMatrix()
            projection(far * MathHelper.SQRT_2)
            fog()
        }

        private companion object {
            const val PASS: Int = 2
            const val CLOUD_HEIGHT: Double = 128.0
        }
    }

    /**
     * 画瞄具时调用：把画面贴到当前模板限制的镜片区域里。镜片效果（畸变、暗角）随后照常处理。
     *
     * @param bounds 镜片在屏幕上的范围 {minU, minV, maxU, maxV}（0..1）
     */
    @JvmStatic
    fun drawLens(bounds: FloatArray?) {
        val framebuffer = target
        if (bounds == null || framebuffer == null || !isReady) {
            return
        }
        VIEWPORT.clear()
        GL11.glGetInteger(GL11.GL_VIEWPORT, VIEWPORT)
        val aspect = VIEWPORT.get(2).toFloat() / VIEWPORT.get(3)
        val radius = maxOf((bounds[2] - bounds[0]) * aspect, bounds[3] - bounds[1]) / 2
        if (radius <= 1.0e-4f || radius > 2f) {
            return
        }
        lensRadius = radius
        val covered = maxOf(coveredRadius, radius)
        // 屏幕的左下角和右上角对应的纹理坐标
        val halfU = covered * 2 / aspect
        val halfV = covered * 2
        val centerU = (bounds[0] + bounds[2]) / 2
        val centerV = (bounds[1] + bounds[3]) / 2
        val minU = 0.5f - centerU / halfU
        val maxU = 0.5f + (1 - centerU) / halfU
        val minV = 0.5f - centerV / halfV
        val maxV = 0.5f + (1 - centerV) / halfV
        drawQuad(framebuffer.framebufferTexture, minU, minV, maxU, maxV)
        ScopeThermalRenderer.placeLensMask { mask -> drawQuad(mask, minU, minV, maxU, maxV) }
    }

    /** 在整个视口画一张纹理；模板测试保持不变，其他状态用完恢复 */
    private fun drawQuad(texture: Int, minU: Float, minV: Float, maxU: Float, maxV: Float) {
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT or GL11.GL_DEPTH_BUFFER_BIT or GL11.GL_TEXTURE_BIT or GL11.GL_CURRENT_BIT or GL11.GL_COLOR_BUFFER_BIT)
        try {
            GL13.glActiveTexture(OpenGlHelper.lightmapTexUnit)
            GL11.glDisable(GL11.GL_TEXTURE_2D)
            GL13.glActiveTexture(OpenGlHelper.defaultTexUnit)
            GL11.glEnable(GL11.GL_TEXTURE_2D)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture)
            GL11.glDisable(GL11.GL_DEPTH_TEST)
            GL11.glDepthMask(false)
            GL11.glDisable(GL11.GL_BLEND)
            GL11.glDisable(GL11.GL_ALPHA_TEST)
            GL11.glDisable(GL11.GL_CULL_FACE)
            GL11.glDisable(GL11.GL_LIGHTING)
            GL11.glDisable(GL11.GL_FOG)
            GL11.glMatrixMode(GL11.GL_TEXTURE)
            GL11.glPushMatrix()
            GL11.glLoadIdentity()
            GL11.glMatrixMode(GL11.GL_PROJECTION)
            GL11.glPushMatrix()
            GL11.glLoadIdentity()
            GL11.glMatrixMode(GL11.GL_MODELVIEW)
            GL11.glPushMatrix()
            GL11.glLoadIdentity()
            GL11.glColor4f(1f, 1f, 1f, 1f)
            GL11.glBegin(GL11.GL_QUADS)
            GL11.glTexCoord2f(minU, minV)
            GL11.glVertex2f(-1f, -1f)
            GL11.glTexCoord2f(maxU, minV)
            GL11.glVertex2f(1f, -1f)
            GL11.glTexCoord2f(maxU, maxV)
            GL11.glVertex2f(1f, 1f)
            GL11.glTexCoord2f(minU, maxV)
            GL11.glVertex2f(-1f, 1f)
            GL11.glEnd()
            GL11.glPopMatrix()
            GL11.glMatrixMode(GL11.GL_PROJECTION)
            GL11.glPopMatrix()
            GL11.glMatrixMode(GL11.GL_TEXTURE)
            GL11.glPopMatrix()
            GL11.glMatrixMode(GL11.GL_MODELVIEW)
        } finally {
            GL11.glPopAttrib()
        }
    }
}
