package com.tacz.legacy.client.renderer.item

import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.client.model.TACZPerspectiveAwareBakedModel
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoDisplay
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoTransform
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType
import net.minecraft.client.renderer.tileentity.TileEntityItemStackRenderer
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * TEISR for ammo items.
 *
 * Context-aware via [TACZPerspectiveAwareBakedModel]:
 * - GUI → flat slot texture
 * - everything else → bedrock model with positioning and scale transforms
 */
@SideOnly(Side.CLIENT)
internal object TACZAmmoItemRenderer : TileEntityItemStackRenderer() {
    override fun renderByItem(stack: ItemStack) {
        renderByItem(stack, 1.0f)
    }

    override fun renderByItem(stack: ItemStack, partialTicks: Float) {
        val item = stack.item
        if (item !is IAmmo) return

        val ammoId = item.getAmmoId(stack)
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()

        val display: AmmoDisplay? = TACZGunPackPresentation.resolveAmmoDisplayId(snapshot, ammoId)?.let(TACZClientAssetManager::getAmmoDisplay)
        if (display == null) {
            // 与上游一样：没有这个弹药 ID 时画错误材质提醒
            SlotTextureRenderer.renderMissing()
            return
        }

        val transformType = TACZPerspectiveAwareBakedModel.getCurrentTransformType()

        // 与上游一样只有 GUI 用平面图标，手持、掉落、展示框、头上都是 3D 模型
        if (transformType == TransformType.GUI) {
            SlotTextureRenderer.render(display.slotTextureLocation)
            return
        }

        val modelLoc: ResourceLocation? = display.modelLocation
        val textureLoc: ResourceLocation? = display.modelTexture
        val model = if (modelLoc != null) TACZClientAssetManager.getAmmoModel(modelLoc) else null
        val registeredTexture: ResourceLocation? = if (textureLoc != null) TACZClientAssetManager.getTextureLocation(textureLoc) else null

        if (model == null || registeredTexture == null) {
            SlotTextureRenderer.render(display.slotTextureLocation)
            return
        }

        GlStateManager.pushMatrix()
        Minecraft.getMinecraft().textureManager.bindTexture(registeredTexture)

        GlStateManager.translate(0.5f, 2.0f, 0.5f)
        GlStateManager.scale(-1f, -1f, 1f)

        val transform: AmmoTransform = display.transform ?: AmmoTransform.getDefault()
        val contextScale = ItemPositioning.scaleFor(transformType, transform.scale)
        val node = when (transformType) {
            TransformType.FIXED -> model.fixedOriginPath
            TransformType.GROUND -> model.groundOriginPath
            TransformType.THIRD_PERSON_RIGHT_HAND, TransformType.THIRD_PERSON_LEFT_HAND -> model.thirdPersonHandOriginPath
            else -> null
        }
        ItemPositioning.applyNode(node, contextScale)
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

        model.render()

        GlStateManager.disableBlend()
        GlStateManager.disableRescaleNormal()
        GlStateManager.popMatrix()
    }
}
