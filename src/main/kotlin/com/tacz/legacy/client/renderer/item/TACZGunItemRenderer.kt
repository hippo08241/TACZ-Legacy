package com.tacz.legacy.client.renderer.item

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.client.model.BedrockAnimatedModel
import com.tacz.legacy.client.model.BedrockGunModel
import com.tacz.legacy.client.model.TACZPerspectiveAwareBakedModel
import com.tacz.legacy.client.model.bedrock.BedrockModel
import com.tacz.legacy.client.model.functional.BeamRenderer
import com.tacz.legacy.client.model.functional.MuzzleFlashRender
import com.tacz.legacy.client.model.functional.ShellRender
import com.tacz.legacy.client.renderer.RenderDistance
import com.tacz.legacy.integration.lumenized.TACZBloomBridge
import com.tacz.legacy.client.resource.GunAssetPreloader
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.GunDisplayInstance
import com.tacz.legacy.client.resource.pojo.TransformScale
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay
import com.tacz.legacy.client.resource.pojo.display.gun.GunTransform
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.integration.shaderpack.ShaderPacks
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.block.model.ItemCameraTransforms
import net.minecraft.client.renderer.tileentity.TileEntityItemStackRenderer
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * TEISR (TileEntityItemStackRenderer) for gun items.
 *
 * Context-aware rendering via [TACZPerspectiveAwareBakedModel]:
 * - **GUI** → flat slot texture
 * - **First person** → skipped (handled by FirstPersonRenderGunEvent)
 * - **Third person right hand** → 3D bedrock model with gun pack texture
 * - **Third person left hand** → skipped (upstream convention)
 * - **Dropped, fixed, head** → 3D bedrock model
 * - outside first person the low-poly model is used according to [RenderDistance]
 *
 * Positioning for FIXED / GROUND / THIRD_PERSON contexts is derived at render time
 * from the gun model's own positioning nodes (root/positioning/fixed/ground/thirdperson_hand),
 * instead of relying on a per-item-model `display` block. See [ItemPositioning].
 */
@SideOnly(Side.CLIENT)
internal object TACZGunItemRenderer : TileEntityItemStackRenderer() {
    override fun renderByItem(stack: ItemStack) {
        renderByItem(stack, 1.0f)
    }

    override fun renderByItem(stack: ItemStack, partialTicks: Float) {
        val item = stack.item
        if (item !is IGun) return

        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val gunId = item.getGunId(stack)

        val displayId = TACZGunPackPresentation.resolveGunDisplayId(snapshot, gunId)
        val display: GunDisplay? = displayId?.let(TACZClientAssetManager::getGunDisplay)
        if (displayId == null || display == null) {
            // 与上游一样：没有这个枪械 ID 时画错误材质提醒
            SlotTextureRenderer.renderMissing()
            return
        }
        val transformType = TACZPerspectiveAwareBakedModel.getCurrentTransformType()

        // First person is usually handled by FirstPersonRenderGunEvent.
        // If that hook bails out early (missing display instance, texture, etc.),
        // allow the TEISR to act as a last-resort visual fallback instead of
        // making the gun disappear entirely.

        // Third person left hand — skip per upstream convention
        if (transformType == ItemCameraTransforms.TransformType.THIRD_PERSON_LEFT_HAND) {
            return
        }

        // 与上游一样只有 GUI 用平面图标；掉落物、展示框、第三人称挂在身上的枪都是 3D 模型，位置由模型的定位组决定
        if (transformType == ItemCameraTransforms.TransformType.GUI) {
            SlotTextureRenderer.render(display.slotTextureLocation)
            return
        }

        // Third person right hand → 3D model
        val displayInstance = TACZClientAssetManager.getGunDisplayInstance(displayId)
        // 第一次见到的枪在后台读取，读完之前不画
        if (displayInstance != null && !isFirstPerson(transformType) && !GunAssetPreloader.isReady(displayInstance, RenderDistance.useLowPoly())) {
            return
        }
        renderGunModel(stack, display, displayInstance)
    }

    private fun isFirstPerson(transformType: ItemCameraTransforms.TransformType): Boolean =
        transformType == ItemCameraTransforms.TransformType.FIRST_PERSON_LEFT_HAND ||
            transformType == ItemCameraTransforms.TransformType.FIRST_PERSON_RIGHT_HAND

    private fun renderGunModel(stack: ItemStack, display: GunDisplay, displayInstance: GunDisplayInstance?) {
        val transformType = TACZPerspectiveAwareBakedModel.getCurrentTransformType()
        val lowPoly = !isFirstPerson(transformType) && RenderDistance.useLowPoly()
        val lod = if (lowPoly) displayInstance?.lodModel else null
        val lodTexture = lod?.texture?.let(TACZClientAssetManager::getTextureLocation)
        val textureLocation: ResourceLocation = displayInstance?.modelTexture ?: display.modelTexture ?: return
        val registeredTexture: ResourceLocation = lodTexture ?: TACZClientAssetManager.getTextureLocation(textureLocation) ?: return
        val beamRenderContext = when (transformType) {
            ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND -> BeamRenderer.RenderContext.THIRD_PERSON_RIGHT_HAND
            ItemCameraTransforms.TransformType.FIRST_PERSON_LEFT_HAND,
            ItemCameraTransforms.TransformType.FIRST_PERSON_RIGHT_HAND -> BeamRenderer.RenderContext.FIRST_PERSON
            else -> BeamRenderer.RenderContext.NONE
        }

        val runtimeModel = if (lod != null && lodTexture != null) lod.model else displayInstance?.gunModel
        val fallbackModel = if (runtimeModel == null) {
            val modelLocation: ResourceLocation = display.modelLocation ?: return
            TACZClientAssetManager.getStaticBlockModel(modelLocation) ?: return
        } else {
            null
        }

        val transform: GunTransform = displayInstance?.transform ?: display.transform ?: GunTransform.getDefault()
        val scale: TransformScale? = transform.scale

        Minecraft.getMinecraft().textureManager.bindTexture(registeredTexture)

        GlStateManager.pushMatrix()
        GlStateManager.translate(0.5f, 2.0f, 0.5f)
        GlStateManager.scale(-1f, -1f, 1f)

        val contextScale = ItemPositioning.scaleFor(transformType, scale)
        if (runtimeModel is BedrockGunModel) {
            val node = when (transformType) {
                ItemCameraTransforms.TransformType.FIXED -> runtimeModel.fixedOriginPath
                ItemCameraTransforms.TransformType.GROUND -> runtimeModel.groundOriginPath
                ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND,
                ItemCameraTransforms.TransformType.THIRD_PERSON_LEFT_HAND -> runtimeModel.thirdPersonHandOriginPath
                else -> null
            }
            ItemPositioning.applyNode(node, contextScale)
        }
        ItemPositioning.applyScale(contextScale)

        GlStateManager.enableLighting()
        GlStateManager.enableRescaleNormal()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE,
            GlStateManager.DestFactor.ZERO,
        )

        if (runtimeModel != null) {
            runtimeModel.setActiveGunTexture(registeredTexture)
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
                RenderDistance.withLowPolyPass(lowPoly) { runtimeModel.render(stack) }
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
                RenderDistance.withLowPolyPass(lowPoly) { runtimeModel.renderBloom(stack) }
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
        if (ShaderPacks.isRenderShadow()) {
            return
        }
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

    private fun captureBloomIfSupported(
        transformType: ItemCameraTransforms.TransformType,
        texture: ResourceLocation,
        model: BedrockModel?,
        renderBloom: () -> Unit,
    ) {
        if (model == null || !TACZBloomBridge.isEnabled) {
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