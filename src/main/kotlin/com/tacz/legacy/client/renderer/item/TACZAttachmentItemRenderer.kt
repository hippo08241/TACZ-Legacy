package com.tacz.legacy.client.renderer.item

import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.client.model.TACZPerspectiveAwareBakedModel
import com.tacz.legacy.client.model.functional.BeamRenderer
import com.tacz.legacy.client.renderer.RenderDistance
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.index.ClientAttachmentIndex
import com.tacz.legacy.client.resource.pojo.display.attachment.AttachmentDisplay
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType
import net.minecraft.client.renderer.tileentity.TileEntityItemStackRenderer
import net.minecraft.item.ItemStack
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * TEISR for attachment items.
 *
 * Context-aware via [TACZPerspectiveAwareBakedModel]:
 * - GUI → flat slot texture
 * - everything else → bedrock model, positioned by the display section of attachment.json
 */
@SideOnly(Side.CLIENT)
internal object TACZAttachmentItemRenderer : TileEntityItemStackRenderer() {
    override fun renderByItem(stack: ItemStack) {
        renderByItem(stack, 1.0f)
    }

    override fun renderByItem(stack: ItemStack, partialTicks: Float) {
        val item = stack.item
        if (item !is IAttachment) return

        val attachmentId = item.getAttachmentId(stack)
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()

        val display: AttachmentDisplay? = TACZGunPackPresentation.resolveAttachmentDisplayId(snapshot, attachmentId)
            ?.let(TACZClientAssetManager::getAttachmentDisplay)
        if (display == null) {
            // 与上游一样：没有这个配件 ID 时画错误材质提醒
            SlotTextureRenderer.renderMissing()
            return
        }

        val transformType = TACZPerspectiveAwareBakedModel.getCurrentTransformType()

        // 与上游一样只有 GUI 用平面图标，手持、掉落、展示框、头上都是 3D 模型
        if (transformType == TransformType.GUI) {
            SlotTextureRenderer.render(display.slotTextureLocation)
            return
        }

        val attachmentIndex = TACZClientAssetManager.getAttachmentIndex(attachmentId)
        val variant = TACZClientAssetManager.getAttachmentVariantIndex(stack)?.takeIf(ClientAttachmentIndex::hasModel)
        val index = variant?.takeIf { !it.isOverlayVariant } ?: attachmentIndex
        val firstPerson = transformType == TransformType.FIRST_PERSON_LEFT_HAND || transformType == TransformType.FIRST_PERSON_RIGHT_HAND
        val lod = if (!firstPerson && RenderDistance.useLowPoly()) attachmentIndex?.lodModel else null
        val model = lod?.model ?: index?.attachmentModel
        val registeredTexture = (if (lod != null) lod.texture else index?.modelTexture)?.let(TACZClientAssetManager::getTextureLocation)
        if (model == null || registeredTexture == null) {
            SlotTextureRenderer.render(display.slotTextureLocation)
            return
        }

        GlStateManager.pushMatrix()
        Minecraft.getMinecraft().textureManager.bindTexture(registeredTexture)

        GlStateManager.translate(0.5f, 2.0f, 0.5f)
        GlStateManager.scale(-1f, -1f, 1f)

        // Fixed context: rotate 90° like upstream
        if (transformType == TransformType.FIXED) {
            GlStateManager.rotate(-90f, 0f, 1f, 0f)
        }

        GlStateManager.enableLighting()
        GlStateManager.enableRescaleNormal()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE,
            GlStateManager.DestFactor.ZERO,
        )

        val previousBeamContext = BeamRenderer.pushRenderContext(BeamRenderer.RenderContext.NONE)
        try {
            model.render(null, null)
            if (variant != null && variant.isOverlayVariant) {
                variant.modelTexture?.let(TACZClientAssetManager::getTextureLocation)?.let {
                    Minecraft.getMinecraft().textureManager.bindTexture(it)
                    variant.attachmentModel?.render(null, null)
                }
            }
        } finally {
            BeamRenderer.popRenderContext(previousBeamContext)
        }

        GlStateManager.disableBlend()
        GlStateManager.disableRescaleNormal()
        GlStateManager.popMatrix()
    }
}
