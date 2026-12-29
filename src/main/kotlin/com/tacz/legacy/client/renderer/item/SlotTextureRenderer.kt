package com.tacz.legacy.client.renderer.item

import com.tacz.legacy.client.model.SlotModel
import com.tacz.legacy.client.model.TACZPerspectiveAwareBakedModel
import com.tacz.legacy.client.resource.TACZClientAssetManager
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType
import net.minecraft.client.renderer.texture.TextureMap
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/** 用一张贴图表示的物品：GUI 图标、没有模型的物品，以及枪包里找不到的物品（黑紫材质，提醒玩家缺少枪包） */
@SideOnly(Side.CLIENT)
internal object SlotTextureRenderer {
    private val SLOT_MODEL = SlotModel()

    /** 枪包贴图；贴图不存在时画黑紫材质 */
    internal fun render(texture: ResourceLocation?) {
        draw(texture?.let(TACZClientAssetManager::getTextureLocation) ?: TextureMap.LOCATION_MISSING_TEXTURE)
    }

    internal fun renderMissing(): Unit = draw(TextureMap.LOCATION_MISSING_TEXTURE)

    /** 装在枪上的未知配件：当前矩阵已经在配件的定位组上 */
    @JvmStatic
    fun renderMissingAttachment() {
        Minecraft.getMinecraft().textureManager.bindTexture(TextureMap.LOCATION_MISSING_TEXTURE)
        SLOT_MODEL.render()
    }

    private fun draw(texture: ResourceLocation) {
        Minecraft.getMinecraft().textureManager.bindTexture(texture)

        GlStateManager.pushMatrix()
        GlStateManager.translate(0.5f, 1.5f, 0.5f)
        GlStateManager.rotate(180f, 0f, 0f, 1f)

        // GUI 中的槽位贴图是平面图标，应与原版 2D 物品一样不受光照影响，否则会显得发暗
        if (TACZPerspectiveAwareBakedModel.getCurrentTransformType() == TransformType.GUI) {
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
}
