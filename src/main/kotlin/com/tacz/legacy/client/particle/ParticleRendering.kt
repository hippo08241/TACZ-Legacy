package com.tacz.legacy.client.particle

import com.tacz.legacy.client.particle.snowstorm.SnowstormDefinition
import com.tacz.legacy.client.particle.snowstorm.SnowstormEmitter
import com.tacz.legacy.client.particle.snowstorm.SnowstormParticle
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.mixin.minecraft.client.ActiveRenderInfoAccessor
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.ActiveRenderInfo
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.OpenGlHelper
import net.minecraft.client.renderer.Tessellator
import net.minecraft.client.renderer.vertex.DefaultVertexFormats
import net.minecraft.util.math.BlockPos
import net.minecraftforge.client.event.RenderWorldLastEvent
import net.minecraftforge.event.world.WorldEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import net.minecraftforge.fml.common.network.FMLNetworkEvent
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f
import org.lwjgl.opengl.GL11
import kotlin.math.cos
import kotlin.math.sin

/** 相机相关的世界信息（1.12 没有独立的 Camera 对象） */
@SideOnly(Side.CLIENT)
internal object ParticleCamera {
    /** 渲染坐标原点：相机实体插值后的脚底位置 */
    fun renderOrigin(): DoubleArray? {
        val manager = Minecraft.getMinecraft().renderManager ?: return null
        return doubleArrayOf(manager.viewerPosX, manager.viewerPosY, manager.viewerPosZ)
    }

    /** 相机（眼睛）的世界坐标 */
    fun cameraWorldPosition(): DoubleArray? {
        val origin = renderOrigin() ?: return null
        val offset = ActiveRenderInfo.getCameraPosition()
        return doubleArrayOf(origin[0] + offset.x, origin[1] + offset.y, origin[2] + offset.z)
    }

    /** 本帧世界视图矩阵（世界坐标相对渲染原点 → 眼睛空间） */
    fun viewMatrix(): Matrix4f {
        val buffer = ActiveRenderInfoAccessor.`tacz$getModelview`()
        val copy = buffer.duplicate()
        copy.position(0)
        return Matrix4f().set(copy)
    }

    /** 第三人称枪口：当前模型视图矩阵 → 世界变换（平移为绝对世界坐标） */
    fun modelViewToWorld(modelView: Matrix4f): Matrix4f? {
        val origin = renderOrigin() ?: return null
        val world = Matrix4f(viewMatrix()).invert().mul(modelView)
        world.m30((world.m30() + origin[0]).toFloat())
        world.m31((world.m31() + origin[1]).toFloat())
        world.m32((world.m32() + origin[2]).toFloat())
        return world
    }
}

/** 把 Snowstorm 粒子画成面向相机的四边形（1.12 立即模式） */
@SideOnly(Side.CLIENT)
internal object ParticleRenderer {
    private const val FULL_BRIGHT = 240

    private fun bindMaterial(definition: SnowstormDefinition, firstPerson: Boolean): Boolean {
        val texture = definition.texture ?: return false
        val registered = TACZClientAssetManager.getTextureLocation(texture) ?: return false
        Minecraft.getMinecraft().textureManager.bindTexture(registered)
        GlStateManager.enableBlend()
        GlStateManager.enableAlpha()
        GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f)
        when (definition.material) {
            SnowstormDefinition.Material.PARTICLES_OPAQUE -> {
                GlStateManager.disableBlend()
                GlStateManager.depthMask(true)
            }
            SnowstormDefinition.Material.PARTICLES_ALPHA, SnowstormDefinition.Material.PARTICLES_BLEND -> {
                GlStateManager.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA)
                GlStateManager.depthMask(true)
            }
            SnowstormDefinition.Material.PARTICLES_ADD, SnowstormDefinition.Material.ENERGY_SWIRL, SnowstormDefinition.Material.PARTICLES_EMISSIVE -> {
                // 上游：第一人称用 ADDITIVE_TRANSPARENCY(ONE, ONE)，世界粒子用 (SRC_ALPHA, ONE)
                if (firstPerson) {
                    GlStateManager.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE)
                    if (definition.material == SnowstormDefinition.Material.ENERGY_SWIRL) GlStateManager.disableAlpha()
                } else {
                    GlStateManager.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE)
                }
                GlStateManager.depthMask(false)
            }
        }
        return true
    }

    private fun restoreState() {
        GlStateManager.depthMask(true)
        GlStateManager.enableAlpha()
        GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f)
        GlStateManager.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA)
        GlStateManager.disableBlend()
    }

    private fun quad(
        buffer: net.minecraft.client.renderer.BufferBuilder,
        p: SnowstormParticle,
        cx: Double, cy: Double, cz: Double,
        right: Vector3f, up: Vector3f, scale: Float, sky: Int, block: Int,
    ) {
        val hw = p.width * scale
        val hh = p.height * scale
        val ax = right.x * hw; val ay = right.y * hw; val az = right.z * hw
        val bx = up.x * hh; val by = up.y * hh; val bz = up.z * hh
        buffer.pos(cx - ax - bx, cy - ay - by, cz - az - bz).tex(p.u0.toDouble(), p.v1.toDouble()).color(p.r, p.g, p.b, p.a).lightmap(sky, block).endVertex()
        buffer.pos(cx - ax + bx, cy - ay + by, cz - az + bz).tex(p.u0.toDouble(), p.v0.toDouble()).color(p.r, p.g, p.b, p.a).lightmap(sky, block).endVertex()
        buffer.pos(cx + ax + bx, cy + ay + by, cz + az + bz).tex(p.u1.toDouble(), p.v0.toDouble()).color(p.r, p.g, p.b, p.a).lightmap(sky, block).endVertex()
        buffer.pos(cx + ax - bx, cy + ay - by, cz + az - bz).tex(p.u1.toDouble(), p.v1.toDouble()).color(p.r, p.g, p.b, p.a).lightmap(sky, block).endVertex()
    }

    private fun spin(right: Vector3f, up: Vector3f, degrees: Float) {
        if (degrees == 0f) return
        val rad = Math.toRadians(degrees.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val rx = right.x * c + up.x * s; val ry = right.y * c + up.y * s; val rz = right.z * c + up.z * s
        val ux = -right.x * s + up.x * c; val uy = -right.y * s + up.y * c; val uz = -right.z * s + up.z * c
        right.set(rx, ry, rz)
        up.set(ux, uy, uz)
    }

    /**
     * 第一人称局部粒子：在手部渲染 pass 中、枪体渲染之后调用。
     * @param basePose 第一人称基准矩阵（手部视图空间）
     */
    fun renderFirstPerson(basePose: Matrix4f) {
        val emitters = FirstPersonParticleSystem.activeEmitters
        if (emitters.none { it.particles.isNotEmpty() }) return
        val environmentSky = OpenGlHelper.lastBrightnessY.toInt()
        val environmentBlock = OpenGlHelper.lastBrightnessX.toInt()
        GlStateManager.pushMatrix()
        GlStateManager.loadIdentity()
        GlStateManager.disableLighting()
        GlStateManager.disableCull()
        GlStateManager.color(1f, 1f, 1f, 1f)
        val tessellator = Tessellator.getInstance()
        val buffer = tessellator.buffer
        val center = Vector4f()
        val composed = Matrix4f()
        try {
            for (emitter in emitters) {
                if (emitter.particles.isEmpty()) continue
                val definition = emitter.definition
                if (!bindMaterial(definition, firstPerson = true)) continue
                val lit = definition.particle.environmentLighting
                val sky = if (lit) environmentSky else FULL_BRIGHT
                val block = if (lit) environmentBlock else FULL_BRIGHT
                buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.PARTICLE_POSITION_TEX_COLOR_LMAP)
                for (p in emitter.particles) {
                    val pose = if (emitter.localPosition && !p.fpDetached) composed.set(basePose).mul(emitter.getEmitterTransform()) else basePose
                    pose.transform(center.set(p.x, p.y, p.z, 1f))
                    val right = Vector3f(1f, 0f, 0f)
                    val up = Vector3f(0f, 1f, 0f)
                    spin(right, up, p.rotation)
                    quad(buffer, p, center.x.toDouble(), center.y.toDouble(), center.z.toDouble(), right, up, p.spawnScale, sky, block)
                }
                tessellator.draw()
            }
        } finally {
            restoreState()
            GlStateManager.enableCull()
            GlStateManager.popMatrix()
        }
    }

    /** 世界粒子：RenderWorldLastEvent 中调用，此时模型视图矩阵为世界视图矩阵 */
    fun renderWorld(partialTicks: Float) {
        val particles = WorldParticleManager.particles
        if (particles.isEmpty()) return
        val mc = Minecraft.getMinecraft()
        val world = mc.world ?: return
        val origin = ParticleCamera.renderOrigin() ?: return
        val view = ParticleCamera.viewMatrix()
        val inverseView = Matrix4f(view).invert()
        val cameraRight = inverseView.transformDirection(Vector3f(1f, 0f, 0f)).normalize()
        val cameraUp = inverseView.transformDirection(Vector3f(0f, 1f, 0f)).normalize()
        val currentWorldScale = MuzzleParticleManager.worldParticleScale()
        val follow = Vector3f()

        mc.entityRenderer.enableLightmap()
        GlStateManager.disableLighting()
        GlStateManager.disableCull()
        GlStateManager.color(1f, 1f, 1f, 1f)
        val tessellator = Tessellator.getInstance()
        val buffer = tessellator.buffer
        try {
            for ((definition, group) in particles.groupBy { it.emitter.definition }) {
                if (!bindMaterial(definition, firstPerson = false)) continue
                val lit = definition.particle.environmentLighting
                val facingY = definition.particle.billboard?.facingMode == SnowstormDefinition.FacingMode.ROTATE_Y ||
                    definition.particle.billboard?.facingMode == SnowstormDefinition.FacingMode.LOOKAT_Y
                buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.PARTICLE_POSITION_TEX_COLOR_LMAP)
                for (p in group) {
                    var wx: Double
                    var wy: Double
                    var wz: Double
                    val local = p.followLocal
                    if (local != null) {
                        p.emitter.getWorldTransform().transformPosition(local[0], local[1], local[2], follow)
                        wx = follow.x.toDouble(); wy = follow.y.toDouble(); wz = follow.z.toDouble()
                    } else {
                        wx = p.prevX + (p.worldX - p.prevX) * partialTicks
                        wy = p.prevY + (p.worldY - p.prevY) * partialTicks
                        wz = p.prevZ + (p.worldZ - p.prevZ) * partialTicks
                    }
                    val right = Vector3f(cameraRight)
                    val up = if (facingY) Vector3f(0f, 1f, 0f) else Vector3f(cameraUp)
                    if (facingY) right.set(cameraRight.x, 0f, cameraRight.z).normalize()
                    spin(right, up, p.prevRotation + (p.rotation - p.prevRotation) * partialTicks)
                    var scale = p.spawnScale
                    if (p.birthFovScale > 1.0e-4f) scale *= currentWorldScale / p.birthFovScale
                    var sky = FULL_BRIGHT
                    var block = FULL_BRIGHT
                    if (lit) {
                        val light = world.getCombinedLight(BlockPos(wx, wy, wz), 0)
                        sky = light shr 16 and 0xFFFF
                        block = light and 0xFFFF
                    }
                    quad(buffer, p, wx - origin[0], wy - origin[1], wz - origin[2], right, up, scale, sky, block)
                }
                tessellator.draw()
            }
        } finally {
            restoreState()
            GlStateManager.enableCull()
            mc.entityRenderer.disableLightmap()
        }
    }
}

/** 粒子系统的事件驱动：每帧更新第一人称、每 tick 更新世界粒子、世界渲染末尾绘制 */
@SideOnly(Side.CLIENT)
internal object ParticleEventHandler {
    /** 世界实体渲染阶段（渲染 tick 开始 → RenderWorldLastEvent），用于排除背包界面里的玩家预览 */
    @JvmStatic
    var isWorldEntityPass: Boolean = false
        private set

    @SubscribeEvent
    @JvmStatic
    fun onRenderTick(event: TickEvent.RenderTickEvent) {
        if (event.phase != TickEvent.Phase.START) {
            isWorldEntityPass = false
            return
        }
        isWorldEntityPass = true
        FirstPersonParticleSystem.tick()
    }

    @SubscribeEvent
    @JvmStatic
    fun onClientTick(event: TickEvent.ClientTickEvent) {
        if (event.phase != TickEvent.Phase.END) return
        val mc = Minecraft.getMinecraft()
        if (mc.world == null) {
            clearAll()
            return
        }
        if (mc.isGamePaused) return
        WorldParticleManager.tick()
    }

    @SubscribeEvent
    @JvmStatic
    fun onRenderWorldLast(event: RenderWorldLastEvent) {
        isWorldEntityPass = false
        ParticleRenderer.renderWorld(event.partialTicks)
    }

    @SubscribeEvent
    @JvmStatic
    fun onWorldUnload(event: WorldEvent.Unload) {
        if (event.world.isRemote) clearAll()
    }

    @SubscribeEvent
    @JvmStatic
    fun onDisconnect(event: FMLNetworkEvent.ClientDisconnectionFromServerEvent) {
        Minecraft.getMinecraft().addScheduledTask { clearAll() }
    }

    fun clearAll() {
        FirstPersonParticleSystem.clear()
        WorldParticleManager.clear()
        MuzzleParticleManager.clear()
        ThirdPersonMuzzleParticleManager.clear()
    }
}

/** 供 Java 调用方使用：第一人称枪体渲染后绑定并绘制局部粒子 */
@SideOnly(Side.CLIENT)
internal object FirstPersonMuzzleHooks {
    @JvmStatic
    fun afterGunRendered(basePose: Matrix4f, muzzleBone: Matrix4f?) {
        MuzzleParticleManager.spawnAndBind(basePose, muzzleBone)
        ParticleRenderer.renderFirstPerson(basePose)
    }

    @Suppress("unused")
    private fun debugEmitterCount(): Int = FirstPersonParticleSystem.activeEmitters.size + WorldParticleManager.particles.size
}

@Suppress("unused")
private fun SnowstormEmitter.debugName(): String = definition.identifier.toString()
