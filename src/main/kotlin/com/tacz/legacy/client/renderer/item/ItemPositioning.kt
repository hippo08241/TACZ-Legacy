package com.tacz.legacy.client.renderer.item

import com.tacz.legacy.client.model.bedrock.BedrockPart
import com.tacz.legacy.client.resource.pojo.TransformScale
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.joml.Vector3f

/** 枪和弹药共用的物品定位（上游 GunItemTransforms / AmmoItemRenderer 的同名方法） */
@SideOnly(Side.CLIENT)
internal object ItemPositioning {
    /** display 数据里该视角的缩放；没有配置时为 null */
    fun scaleFor(transformType: TransformType, scale: TransformScale?): Vector3f? = when (transformType) {
        TransformType.FIXED -> scale?.fixed
        TransformType.GROUND -> scale?.ground
        TransformType.THIRD_PERSON_RIGHT_HAND, TransformType.THIRD_PERSON_LEFT_HAND -> scale?.thirdPerson
        else -> null
    }

    /** 以 Y=1.5 为中心缩放 */
    fun applyScale(scale: Vector3f?) {
        if (scale == null) {
            return
        }
        GlStateManager.translate(0f, 1.5f, 0f)
        GlStateManager.scale(scale.x(), scale.y(), scale.z())
        GlStateManager.translate(0f, -1.5f, 0f)
    }

    /**
     * 从末端骨骼到根骨骼逐个套用变换的逆（位移与旋转，不含缩放），
     * 让定位组（fixed / ground / thirdperson_hand）的原点落在当前原点上。
     */
    fun applyNode(nodePath: List<BedrockPart>?, nodeScale: Vector3f?) {
        if (nodePath.isNullOrEmpty()) {
            return
        }
        val scale = nodeScale ?: Vector3f(1f, 1f, 1f)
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
            val y = if (part.parent != null) -part.y * scale.y() / 16f else (1.5f - part.y / 16f) * scale.y()
            GlStateManager.translate(-part.x * scale.x() / 16f, y, -part.z * scale.z() / 16f)
        }
        GlStateManager.translate(0f, -1.5f, 0f)
    }
}
