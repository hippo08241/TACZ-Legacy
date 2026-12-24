package com.tacz.legacy.client.renderer.other

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.pojo.display.gun.LayerGunShow
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.block.model.ItemCameraTransforms
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack

/**
 * 第三人称下把副手和快捷栏里的枪挂在身上（与上游 HumanoidOffhandRender 一致）。
 * 摆放参数来自枪包 display 文件的 offhand_show / hotbar_show，在手持物品层（LayerHeldItem）结束时渲染，
 * 此时的坐标系就是模型空间（原点在头顶、Y 轴向下，与上游的 ItemInHandLayer 相同）。
 */
public object HumanoidGunShowRender {
    @JvmStatic
    public fun renderGun(entity: EntityLivingBase) {
        if (LegacyConfigManager.client.disableThirdPersonOffhandAndHotbarGunRender) {
            return
        }
        renderOffhandGun(entity)
        if (entity is EntityPlayer) {
            renderHotbarGuns(entity)
        }
    }

    private fun renderOffhandGun(entity: EntityLivingBase) {
        val stack = entity.heldItemOffhand
        if (stack.item !is IGun) {
            return
        }
        val display = resolveDisplay(stack) ?: return
        renderGunItem(entity, stack, display.offhandShow)
    }

    private fun renderHotbarGuns(player: EntityPlayer) {
        val inventory = player.inventory
        for (slot in 0 until 9) {
            if (slot == inventory.currentItem) {
                continue
            }
            val stack = inventory.getStackInSlot(slot)
            if (stack.item !is IGun) {
                continue
            }
            val show = resolveDisplay(stack)?.hotbarShow?.get(slot.toString()) ?: continue
            renderGunItem(player, stack, show)
        }
    }

    private fun resolveDisplay(stack: ItemStack) =
        LegacyRuntimeTooltipSupport.resolveGunDisplayId(stack)?.let(TACZClientAssetManager::getGunDisplay)

    private fun renderGunItem(entity: EntityLivingBase, stack: ItemStack, show: LayerGunShow) {
        val pos = show.pos
        val rotate = show.rotate
        val scale = show.scale
        GlStateManager.pushMatrix()
        try {
            GlStateManager.translate(-pos.x / 16.0f, 1.5f - pos.y / 16.0f, pos.z / 16.0f)
            GlStateManager.scale(-scale.x, -scale.y, scale.z)
            // 与上游 MathUtil.toQuaternion 相同的 Z -> Y -> X 欧拉角顺序
            GlStateManager.rotate(rotate.z, 0.0f, 0.0f, 1.0f)
            GlStateManager.rotate(rotate.y, 0.0f, 1.0f, 0.0f)
            GlStateManager.rotate(rotate.x, 1.0f, 0.0f, 0.0f)
            Minecraft.getMinecraft().itemRenderer.renderItem(entity, stack, ItemCameraTransforms.TransformType.FIXED)
        } finally {
            GlStateManager.popMatrix()
        }
    }
}
