package com.tacz.legacy.client.renderer.entity

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.resource.InternalBedrockModels
import com.tacz.legacy.client.event.FirstPersonRenderGunEvent
import com.tacz.legacy.client.model.BedrockAmmoModel
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoDisplay
import com.tacz.legacy.common.entity.EntityKineticBullet
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.util.ColorHex
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.BufferBuilder
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.Tessellator
import net.minecraft.client.renderer.culling.ICamera
import net.minecraft.client.renderer.entity.Render
import net.minecraft.client.renderer.entity.RenderManager
import net.minecraft.client.renderer.texture.TextureMap
import net.minecraft.client.renderer.vertex.DefaultVertexFormats
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.Vec3d
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.joml.Vector3f
import org.lwjgl.opengl.GL11
import java.util.LinkedHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

@SideOnly(Side.CLIENT)
internal class RenderKineticBullet(renderManager: RenderManager) : Render<EntityKineticBullet>(renderManager) {
    companion object {
        private const val CAMERA_SETUP_YAW_OFFSET = 180.0f

        private val ammoModelCache = LinkedHashMap<ResourceLocation, BedrockAmmoModel?>()
        private val defaultTracerTexture = ResourceLocation(TACZLegacy.MOD_ID, "textures/entity/basic_bullet.png")
    }

    override fun doRender(entity: EntityKineticBullet, x: Double, y: Double, z: Double, entityYaw: Float, partialTicks: Float) {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val ammoDisplayId = TACZGunPackPresentation.resolveAmmoDisplayId(snapshot, entity.ammoId)
        val ammoDisplay = ammoDisplayId?.let(TACZClientAssetManager::getAmmoDisplay)
        val gunDisplay = TACZClientAssetManager.getGunDisplay(entity.gunDisplayId)

        GlStateManager.pushMatrix()
        GlStateManager.translate(x.toFloat(), y.toFloat(), z.toFloat())

        renderAmmoModel(entity, ammoDisplay, partialTicks)
        if (entity.isTracerAmmo()) {
            val tracerColorText = gunDisplay?.gunAmmo?.tracerColor ?: ammoDisplay?.tracerColor
            renderTracer(entity, tracerColorText, partialTicks, x, y, z)
        }

        GlStateManager.popMatrix()
    }

    override fun shouldRender(livingEntity: EntityKineticBullet, camera: ICamera, cameraX: Double, cameraY: Double, cameraZ: Double): Boolean {
        var aabb = livingEntity.renderBoundingBox.grow(0.5)
        if (aabb.hasNaN() || aabb.averageEdgeLength == 0.0) {
            aabb = AxisAlignedBB(
                livingEntity.posX - 2.0,
                livingEntity.posY - 2.0,
                livingEntity.posZ - 2.0,
                livingEntity.posX + 2.0,
                livingEntity.posY + 2.0,
                livingEntity.posZ + 2.0,
            )
        }
        return livingEntity.isInRangeToRender3d(cameraX, cameraY, cameraZ) &&
            (livingEntity.ignoreFrustumCheck || camera.isBoundingBoxInFrustum(aabb))
    }

    override fun getEntityTexture(entity: EntityKineticBullet): ResourceLocation = TextureMap.LOCATION_MISSING_TEXTURE

    private fun renderAmmoModel(entity: EntityKineticBullet, ammoDisplay: AmmoDisplay?, partialTicks: Float) {
        val display = ammoDisplay ?: return
        val entityDisplay = display.ammoEntity ?: return
        val modelLocation = entityDisplay.modelLocation ?: return
        val modelData = TACZClientAssetManager.getModel(modelLocation) ?: return
        val ammoModel = ammoModelCache.getOrPut(modelLocation) { BedrockAmmoModel(modelData.pojo, modelData.version) } ?: return
        val textureLocation = entityDisplay.modelTexture?.let(TACZClientAssetManager::getTextureLocation) ?: return

        val yaw = entity.prevRotationYaw + (entity.rotationYaw - entity.prevRotationYaw) * partialTicks - 180.0f
        val pitch = entity.prevRotationPitch + (entity.rotationPitch - entity.prevRotationPitch) * partialTicks

        GlStateManager.pushMatrix()
        Minecraft.getMinecraft().textureManager.bindTexture(textureLocation)
        GlStateManager.rotate(yaw, 0.0f, 1.0f, 0.0f)
        GlStateManager.rotate(pitch, 1.0f, 0.0f, 0.0f)
        GlStateManager.translate(0.0f, 1.5f, 0.0f)
        GlStateManager.scale(-1.0f, -1.0f, 1.0f)
        GlStateManager.enableLighting()
        GlStateManager.enableRescaleNormal()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE,
            GlStateManager.DestFactor.ZERO,
        )
        ammoModel.render()
        GlStateManager.disableBlend()
        GlStateManager.disableRescaleNormal()
        GlStateManager.popMatrix()
    }

    private fun renderTracer(entity: EntityKineticBullet, tracerColorText: String?, partialTicks: Float, renderX: Double, renderY: Double, renderZ: Double) {
        val shooter = entity.getShooterForRender() ?: return
        val mc = Minecraft.getMinecraft()
        val isFirstPerson = shooter == mc.player && mc.gameSettings.thirdPersonView == 0
        val bulletPosition = entity.interpolatePosition(partialTicks)
        val eyePosition = shooter.getPositionEyes(partialTicks)
        val disToEye = bulletPosition.distanceTo(eyePosition)
        var trailLength = 0.85 * sqrt(entity.motionX * entity.motionX + entity.motionY * entity.motionY + entity.motionZ * entity.motionZ)
        trailLength = min(trailLength, disToEye * 0.8)
        if (trailLength <= 1.0E-4) {
            return
        }

        val width = (0.005f * max(1.0, disToEye / 3.5)).toFloat()
        val rgb = tracerColorText.toRgbColor()
        if (entity.ticksExisted < 5 && disToEye <= 2.0) {
            return
        }

        GlStateManager.pushMatrix()
        if (isFirstPerson) {
            var firstPersonOffset = entity.firstPersonRenderOffset
            if (firstPersonOffset == null) {
                firstPersonOffset = FirstPersonRenderGunEvent.getCachedMuzzleRenderOffset()
                val player = mc.player
                if (firstPersonOffset != null && player != null) {
                    val muzzleCameraPitch = FirstPersonRenderGunEvent.getCachedMuzzleCameraPitch()
                    val muzzleCameraYawRaw = FirstPersonRenderGunEvent.getCachedMuzzleCameraYaw()
                    val muzzleCameraYaw = normalizeTracerCameraYaw(muzzleCameraYawRaw)
                    val currentCachedCameraPitch = FirstPersonRenderGunEvent.getCachedCameraPitch()
                    val currentCachedCameraYawRaw = FirstPersonRenderGunEvent.getCachedCameraYaw()
                    val currentCachedCameraYaw = normalizeTracerCameraYaw(currentCachedCameraYawRaw)
                    entity.firstPersonRenderOffset = Vector3f(firstPersonOffset)
                    // Use the CURRENT frame's camera angle for the sandwich rotation.
                    // The GL modelview has the current frame's orientCamera rotation baked in;
                    // the sandwich must undo exactly that rotation, not the previous frame's.
                    // Upstream uses camera.getYRot() which is also the current frame's angle.
                    entity.firstPersonCameraPitch = currentCachedCameraPitch
                        ?: muzzleCameraPitch
                        ?: (player.prevRotationPitch + (player.rotationPitch - player.prevRotationPitch) * partialTicks)
                    entity.firstPersonCameraYaw = currentCachedCameraYaw
                        ?: muzzleCameraYaw
                        ?: (player.prevRotationYaw + (player.rotationYaw - player.prevRotationYaw) * partialTicks)
                }
            }
            val cameraYaw = entity.firstPersonCameraYaw
            val cameraPitch = entity.firstPersonCameraPitch
            if (firstPersonOffset != null && cameraYaw != null && cameraPitch != null) {
                val offsetReducer = max(0.0, (50.0 - disToEye)) / 50.0
                GlStateManager.rotate(-(cameraYaw + 180.0f), 0.0f, 1.0f, 0.0f)
                GlStateManager.rotate(-cameraPitch, 1.0f, 0.0f, 0.0f)
                GlStateManager.translate(
                    firstPersonOffset.x * offsetReducer.toFloat(),
                    firstPersonOffset.y * offsetReducer.toFloat(),
                    firstPersonOffset.z * offsetReducer.toFloat(),
                )
                GlStateManager.rotate(cameraPitch, 1.0f, 0.0f, 0.0f)
                GlStateManager.rotate(cameraYaw + 180.0f, 0.0f, 1.0f, 0.0f)
            }
        }
        // Bullet orientation uses entity rotation (matching upstream TACZ convention).
        // Upstream: Axis.YP(lerp(yRotO, yRot) - 180), Axis.XP(lerp(xRotO, xRot))
        // The sandwich applies camera angles; bullet orientation uses entity rotation.
        // setPositionAndRotationDirect is overridden to prevent byte-truncated rotation
        // from server sync, so entity rotation tracks bullet motion direction precisely.
        val yaw = entity.prevRotationYaw + (entity.rotationYaw - entity.prevRotationYaw) * partialTicks - 180.0f
        val pitch = entity.prevRotationPitch + (entity.rotationPitch - entity.prevRotationPitch) * partialTicks
        GlStateManager.rotate(yaw, 0.0f, 1.0f, 0.0f)
        GlStateManager.rotate(pitch, 1.0f, 0.0f, 0.0f)
        GlStateManager.translate(0.0f, if (isFirstPerson) 0.0f else -0.2f, (trailLength / 2.0).toFloat())
        GlStateManager.scale(width, width, trailLength.toFloat())
        if (!drawTracerModel(rgb[0], rgb[1], rgb[2])) {
            drawTracerBeam(rgb[0], rgb[1], rgb[2])
        }
        GlStateManager.popMatrix()
    }

    private fun drawTracerModel(red: Float, green: Float, blue: Float): Boolean {
        val tracerModel = InternalBedrockModels.get("basic_bullet") ?: return false
        val mc = Minecraft.getMinecraft()
        mc.textureManager.bindTexture(defaultTracerTexture)
        GlStateManager.enableTexture2D()
        GlStateManager.disableLighting()
        GlStateManager.disableCull()
        GlStateManager.enableBlend()
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE)
        GlStateManager.depthMask(false)
        GlStateManager.color(red, green, blue, 1.0f)
        tracerModel.render()
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f)
        GlStateManager.depthMask(true)
        GlStateManager.disableBlend()
        GlStateManager.enableCull()
        GlStateManager.enableLighting()
        return true
    }

    private fun drawTracerBeam(red: Float, green: Float, blue: Float) {
        GlStateManager.disableTexture2D()
        GlStateManager.disableLighting()
        GlStateManager.disableCull()
        GlStateManager.enableBlend()
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE)
        GlStateManager.depthMask(false)

        val tessellator = Tessellator.getInstance()
        val buffer = tessellator.buffer
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR)
        addCrossQuad(buffer, red, green, blue, 0.85f, 0.1f)
        tessellator.draw()

        GlStateManager.depthMask(true)
        GlStateManager.disableBlend()
        GlStateManager.enableCull()
        GlStateManager.enableLighting()
        GlStateManager.enableTexture2D()
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f)
    }

    private fun addCrossQuad(buffer: BufferBuilder, red: Float, green: Float, blue: Float, headAlpha: Float, tailAlpha: Float) {
        addQuad(buffer, -0.5f, 0.0f, -0.5f, 0.5f, 0.0f, 0.5f, red, green, blue, headAlpha, tailAlpha)
        addQuad(buffer, 0.0f, -0.5f, -0.5f, 0.0f, 0.5f, 0.5f, red, green, blue, headAlpha, tailAlpha)
    }

    private fun addQuad(
        buffer: BufferBuilder,
        fromX: Float,
        fromY: Float,
        fromZ: Float,
        toX: Float,
        toY: Float,
        toZ: Float,
        red: Float,
        green: Float,
        blue: Float,
        headAlpha: Float,
        tailAlpha: Float,
    ) {
        buffer.pos(fromX.toDouble(), fromY.toDouble(), fromZ.toDouble()).color(red, green, blue, tailAlpha).endVertex()
        buffer.pos(toX.toDouble(), toY.toDouble(), fromZ.toDouble()).color(red, green, blue, tailAlpha).endVertex()
        buffer.pos(toX.toDouble(), toY.toDouble(), toZ.toDouble()).color(red, green, blue, headAlpha).endVertex()
        buffer.pos(fromX.toDouble(), fromY.toDouble(), toZ.toDouble()).color(red, green, blue, headAlpha).endVertex()
    }

    private fun EntityKineticBullet.interpolatePosition(partialTicks: Float): Vec3d {
        val x = lastTickPosX + (posX - lastTickPosX) * partialTicks
        val y = lastTickPosY + (posY - lastTickPosY) * partialTicks
        val z = lastTickPosZ + (posZ - lastTickPosZ) * partialTicks
        return Vec3d(x, y, z)
    }

    private fun String?.toRgbColor(): FloatArray {
        val rgb = ColorHex.colorTextToRgbInt(this ?: "#FFFFFF")
        return floatArrayOf(
            ((rgb shr 16) and 0xFF) / 255.0f,
            ((rgb shr 8) and 0xFF) / 255.0f,
            (rgb and 0xFF) / 255.0f,
        )
    }

    private fun normalizeTracerCameraYaw(cameraYaw: Float?): Float? = cameraYaw?.minus(CAMERA_SETUP_YAW_OFFSET)
}
