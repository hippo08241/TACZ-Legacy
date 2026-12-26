package com.tacz.legacy.client.renderer.item

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.client.model.BedrockAnimatedModel
import com.tacz.legacy.client.model.BedrockGunModel
import com.tacz.legacy.client.model.SlotModel
import com.tacz.legacy.client.model.TACZPerspectiveAwareBakedModel
import com.tacz.legacy.client.model.bedrock.BedrockModel
import com.tacz.legacy.client.model.bedrock.BedrockPart
import com.tacz.legacy.client.model.functional.BeamRenderer
import com.tacz.legacy.client.model.functional.MuzzleFlashRender
import com.tacz.legacy.client.model.functional.ShellRender
import com.tacz.legacy.client.renderer.bloom.TACZBloomBridge
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.GunDisplayInstance
import com.tacz.legacy.client.resource.pojo.TransformScale
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay
import com.tacz.legacy.client.resource.pojo.display.gun.GunTransform
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.block.model.ItemCameraTransforms
import net.minecraft.client.renderer.tileentity.TileEntityItemStackRenderer
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.joml.Vector3f

/**
 * TEISR (TileEntityItemStackRenderer) for gun items.
 *
 * Context-aware rendering via [TACZPerspectiveAwareBakedModel]:
 * - **Item presentation contexts** (GUI, dropped, fixed, head) → flat slot texture
 * - **First person** → skipped (handled by FirstPersonRenderGunEvent)
 * - **Third person right hand** → 3D bedrock model with gun pack texture
 * - **Third person left hand** → skipped (upstream convention)
 *
 * Positioning for FIXED / GROUND / THIRD_PERSON contexts is derived at render time
 * from the gun model's own positioning nodes (root/positioning/fixed/ground/thirdperson_hand),
 * instead of relying on a per-item-model `display` block. See [applyPositioningTransform].
 */
@SideOnly(Side.CLIENT)
internal object TACZGunItemRenderer : TileEntityItemStackRenderer() {
    private val SLOT_MODEL = SlotModel()

    override fun renderByItem(stack: ItemStack) {
        renderByItem(stack, 1.0f)
    }

    override fun renderByItem(stack: ItemStack, partialTicks: Float) {
        val item = stack.item
        if (item !is IGun) return

        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val gunId = item.getGunId(stack)

        val displayId = TACZGunPackPresentation.resolveGunDisplayId(snapshot, gunId) ?: return
        val display: GunDisplay = TACZClientAssetManager.getGunDisplay(displayId) ?: return
        val displayInstance = TACZClientAssetManager.getGunDisplayInstance(displayId)

        val transformType = TACZPerspectiveAwareBakedModel.getCurrentTransformType()

        // First person is usually handled by FirstPersonRenderGunEvent.
        // If that hook bails out early (missing display instance, texture, etc.),
        // allow the TEISR to act as a last-resort visual fallback instead of
        // making the gun disappear entirely.

        // Third person left hand — skip per upstream convention
        if (transformType == ItemCameraTransforms.TransformType.THIRD_PERSON_LEFT_HAND) {
            return
        }

        // Item presentation contexts → flat slot texture.
        // FIXED（展示框、第三人称挂在身上的枪）与上游一致渲染 3D 模型，位置由模型的 fixed 定位组决定
        if (TACZPerspectiveAwareBakedModel.isItemPresentationContext(transformType) &&
            transformType != ItemCameraTransforms.TransformType.FIXED
        ) {
            renderSlotTexture(display)
            return
        }

        // Third person right hand → 3D model
        renderGunModel(stack, display, displayInstance)
    }

    private fun renderSlotTexture(display: GunDisplay) {
        val slotTexLoc = display.slotTextureLocation ?: return
        val registeredSlot = TACZClientAssetManager.getTextureLocation(slotTexLoc) ?: return
        Minecraft.getMinecraft().textureManager.bindTexture(registeredSlot)

        GlStateManager.pushMatrix()
        GlStateManager.translate(0.5f, 1.5f, 0.5f)
        GlStateManager.rotate(180f, 0f, 0f, 1f)

        // GUI 中的槽位贴图是平面图标，应与原版 2D 物品一样不受光照影响，否则会显得发暗
        if (TACZPerspectiveAwareBakedModel.getCurrentTransformType() == ItemCameraTransforms.TransformType.GUI) {
            GlStateManager.disableLighting()
        } else {
            GlStateManager.enableLighting()
        }
        GlStateManager.enableRescaleNormal()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE,
            GlStateManager.DestFactor.ZERO,
        )

        SLOT_MODEL.render()

        GlStateManager.disableBlend()
        GlStateManager.disableRescaleNormal()
        GlStateManager.popMatrix()
    }

    private fun renderGunModel(stack: ItemStack, display: GunDisplay, displayInstance: GunDisplayInstance?) {
        val textureLocation: ResourceLocation = displayInstance?.modelTexture ?: display.modelTexture ?: return
        val registeredTexture: ResourceLocation = TACZClientAssetManager.getTextureLocation(textureLocation) ?: return
        val transformType = TACZPerspectiveAwareBakedModel.getCurrentTransformType()
        val beamRenderContext = when (transformType) {
            ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND -> BeamRenderer.RenderContext.THIRD_PERSON_RIGHT_HAND
            ItemCameraTransforms.TransformType.FIRST_PERSON_LEFT_HAND,
            ItemCameraTransforms.TransformType.FIRST_PERSON_RIGHT_HAND -> BeamRenderer.RenderContext.FIRST_PERSON
            else -> BeamRenderer.RenderContext.NONE
        }

        val runtimeModel = displayInstance?.gunModel
        val fallbackModel = if (runtimeModel == null) {
            val modelLocation: ResourceLocation = display.modelLocation ?: return
            val modelData = TACZClientAssetManager.getModel(modelLocation) ?: return
            BedrockModel(modelData.pojo, modelData.version)
        } else {
            null
        }

        val transform: GunTransform = displayInstance?.transform ?: display.transform ?: GunTransform.getDefault()
        val scale: TransformScale? = transform.scale

        Minecraft.getMinecraft().textureManager.bindTexture(registeredTexture)

        GlStateManager.pushMatrix()
        GlStateManager.translate(0.5f, 2.0f, 0.5f)
        GlStateManager.scale(-1f, -1f, 1f)

        if (runtimeModel is BedrockGunModel) {
            applyPositioningTransform(transformType, scale, runtimeModel)
        }
        applyScaleTransform(transformType, scale)

        GlStateManager.enableLighting()
        GlStateManager.enableRescaleNormal()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE,
            GlStateManager.DestFactor.ZERO,
        )

        displayInstance?.setActiveGunTexture(registeredTexture)
        if (runtimeModel != null) {
            runtimeModel.renderHand = false
            // 枪口火焰/抛壳只属于本地玩家手中正在开火的那把枪：地上的掉落物、展示框、其他玩家手里的枪不应跟着闪
            val isLocalHeldGun = transformType == ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND &&
                stack === Minecraft.getMinecraft().player?.heldItemMainhand
            ShellRender.isSelf = isLocalHeldGun
            MuzzleFlashRender.isSelf = isLocalHeldGun
            // 其他实体（其他玩家等）主手里的枪：按该实体自己的开火时间显示火焰
            val layerEntity = MuzzleFlashRender.currentLayerEntity
            MuzzleFlashRender.thirdPersonEntity = if (!isLocalHeldGun &&
                transformType == ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND &&
                layerEntity != null && stack === layerEntity.heldItemMainhand
            ) layerEntity else null
            MuzzleFlashRender.thirdPersonView = isLocalHeldGun || MuzzleFlashRender.thirdPersonEntity != null
            // 火焰贴图按当前这把枪设置；原来只在第一人称渲染时设置，没在第一人称开过火的枪第三人称看不到火焰
            runtimeModel.muzzleFlashRender?.setActiveMuzzleFlash(display.muzzleFlash)
            val previousBeamContext = BeamRenderer.pushRenderContext(beamRenderContext)
            try {
                runtimeModel.render(stack)
                if (transformType == ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND) {
                    captureThirdPersonMuzzle(stack, runtimeModel)
                }
            } finally {
                BeamRenderer.popRenderContext(previousBeamContext)
                ShellRender.isSelf = false
                MuzzleFlashRender.isSelf = false
                MuzzleFlashRender.thirdPersonEntity = null
                MuzzleFlashRender.thirdPersonView = false
            }
            captureBloomIfSupported(transformType, registeredTexture, runtimeModel) {
                runtimeModel.renderHand = false
                runtimeModel.renderBloom(stack)
            }
            runtimeModel.cleanAnimationTransform()
            runtimeModel.cleanCameraAnimationTransform()
        } else {
            val staticModel = fallbackModel ?: return
            staticModel.render()
            captureBloomIfSupported(transformType, registeredTexture, staticModel) {
                staticModel.renderBloom()
            }
        }

        GlStateManager.disableBlend()
        GlStateManager.disableRescaleNormal()
        GlStateManager.popMatrix()
    }

    private val muzzleCaptureBuffer = org.lwjgl.BufferUtils.createFloatBuffer(16)

    /** 上游 captureThirdPersonMuzzle：把持枪者枪口的模型视图矩阵换算成世界变换，驱动第三人称枪口粒子 */
    private fun captureThirdPersonMuzzle(stack: ItemStack, model: BedrockGunModel) {
        val entity = MuzzleFlashRender.currentLayerEntity ?: return
        if (stack !== entity.heldItemMainhand || !com.tacz.legacy.client.particle.ParticleEventHandler.isWorldEntityPass) return
        val muzzlePath = model.muzzleFlashPosPath
        if (muzzlePath == null || muzzlePath.isEmpty()) return
        GlStateManager.pushMatrix()
        val modelView = try {
            muzzlePath.forEach { it.translateAndRotateAndScale() }
            muzzleCaptureBuffer.clear()
            org.lwjgl.opengl.GL11.glGetFloat(org.lwjgl.opengl.GL11.GL_MODELVIEW_MATRIX, muzzleCaptureBuffer)
            muzzleCaptureBuffer.rewind()
            org.joml.Matrix4f().set(muzzleCaptureBuffer)
        } finally {
            GlStateManager.popMatrix()
        }
        val world = com.tacz.legacy.client.particle.ParticleCamera.modelViewToWorld(modelView) ?: return
        com.tacz.legacy.client.particle.ThirdPersonMuzzleParticleManager.onMuzzleRendered(entity, world)
    }

    /**
     * Walks the gun model's own positioning node (fixed/ground/thirdperson_hand)
     * backwards from leaf to root, applying an approximate inverse of each bone's
     * transform so that the node's local origin lands at the current origin
     * (i.e. "the hand"/"the display stand hook"/etc).
     */
    private fun applyPositioningTransform(
        transformType: ItemCameraTransforms.TransformType,
        scale: TransformScale?,
        model: BedrockGunModel,
    ) {
        val vectorScale = resolveScaleVector(transformType, scale) ?: Vector3f(1f, 1f, 1f)
        when (transformType) {
            ItemCameraTransforms.TransformType.FIXED ->
                applyPositioningNodeTransform(model.fixedOriginPath, vectorScale)
            ItemCameraTransforms.TransformType.GROUND ->
                applyPositioningNodeTransform(model.groundOriginPath, vectorScale)
            ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND,
            ItemCameraTransforms.TransformType.THIRD_PERSON_LEFT_HAND ->
                applyPositioningNodeTransform(model.thirdPersonHandOriginPath, vectorScale)
            else -> Unit
        }
    }

    /**
     * Applies the gun pack's configured per-context scale (transform.scale.fixed/ground/thirdperson)
     * around the Y=1.5 pivot used throughout this renderer.
     */
    private fun applyScaleTransform(transformType: ItemCameraTransforms.TransformType, scale: TransformScale?) {
        val vector = resolveScaleVector(transformType, scale) ?: return
        GlStateManager.translate(0f, 1.5f, 0f)
        GlStateManager.scale(vector.x(), vector.y(), vector.z())
        GlStateManager.translate(0f, -1.5f, 0f)
    }

    private fun resolveScaleVector(
        transformType: ItemCameraTransforms.TransformType,
        scale: TransformScale?,
    ): Vector3f? {
        if (scale == null) {
            return null
        }
        return when (transformType) {
            ItemCameraTransforms.TransformType.FIXED -> scale.fixed
            ItemCameraTransforms.TransformType.GROUND -> scale.ground
            ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND,
            ItemCameraTransforms.TransformType.THIRD_PERSON_LEFT_HAND -> scale.thirdPerson
            else -> null
        }
    }

    private fun applyPositioningNodeTransform(nodePath: List<BedrockPart>?, scale: Vector3f) {
        if (nodePath.isNullOrEmpty()) {
            return
        }
        GlStateManager.translate(0f, 1.5f, 0f)
        for (index in nodePath.size - 1 downTo 0) {
            val part = nodePath[index]
            if (part.xRot != 0f) {
                GlStateManager.rotate(-Math.toDegrees(part.xRot.toDouble()).toFloat(), 1f, 0f, 0f)
            }
            if (part.yRot != 0f) {
                GlStateManager.rotate(-Math.toDegrees(part.yRot.toDouble()).toFloat(), 0f, 1f, 0f)
            }
            if (part.zRot != 0f) {
                GlStateManager.rotate(-Math.toDegrees(part.zRot.toDouble()).toFloat(), 0f, 0f, 1f)
            }
            if (part.parent != null) {
                GlStateManager.translate(-part.x * scale.x() / 16f, -part.y * scale.y() / 16f, -part.z * scale.z() / 16f)
            } else {
                GlStateManager.translate(
                    -part.x * scale.x() / 16f,
                    (1.5f - part.y / 16f) * scale.y(),
                    -part.z * scale.z() / 16f,
                )
            }
        }
        GlStateManager.translate(0f, -1.5f, 0f)
    }

    private fun captureBloomIfSupported(
        transformType: ItemCameraTransforms.TransformType,
        texture: ResourceLocation,
        model: BedrockModel?,
        renderBloom: () -> Unit,
    ) {
        if (model == null) {
            return
        }
        if (transformType == ItemCameraTransforms.TransformType.FIRST_PERSON_LEFT_HAND ||
            transformType == ItemCameraTransforms.TransformType.FIRST_PERSON_RIGHT_HAND
        ) {
            return
        }

        when (model) {
            is BedrockAnimatedModel -> {
                val snapshot = model.captureRenderState()
                TACZBloomBridge.captureCurrentModelBloom(texture) {
                    model.restoreRenderState(snapshot)
                    renderBloom()
                    model.cleanAnimationTransform()
                    model.cleanCameraAnimationTransform()
                }
            }
            else -> {
                TACZBloomBridge.captureCurrentModelBloom(texture, renderBloom)
            }
        }
    }
}