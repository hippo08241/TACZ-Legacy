package com.tacz.legacy.addon.npc.client

import com.tacz.legacy.addon.npc.EntityGunnerNpc
import net.minecraft.client.entity.AbstractClientPlayer
import net.minecraft.client.renderer.entity.Render
import net.minecraft.client.renderer.entity.RenderLivingBase
import net.minecraft.client.renderer.entity.RenderManager
import net.minecraft.client.renderer.entity.RenderPlayer
import net.minecraft.client.renderer.entity.layers.LayerBipedArmor
import net.minecraft.client.renderer.entity.layers.LayerRenderer
import net.minecraft.entity.Entity
import net.minecraft.inventory.EntityEquipmentSlot
import net.minecraft.item.ItemArmor
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation

/** 用玩家的渲染器画 [NpcAvatar]（移植自上游 AutoGunOperatorRenderer） */
internal class RenderGunnerNpc(manager: RenderManager) : Render<EntityGunnerNpc>(manager) {
    private val wide = AvatarRenderer(manager, slim = false)
    private val slim = AvatarRenderer(manager, slim = true)

    init {
        shadowSize = 0.5f
    }

    override fun doRender(npc: EntityGunnerNpc, x: Double, y: Double, z: Double, yaw: Float, partialTicks: Float) {
        val avatar = NpcAvatars.of(npc)
        avatar.copyState()
        val renderer = if (npc.isSlim) slim else wide
        renderer.setRenderOutlines(renderOutlines)
        renderer.doRender(avatar, x, y, z, yaw, partialTicks)
        // 画名字
        super.doRender(npc, x, y, z, yaw, partialTicks)
    }

    /** 与原版生物相同：准星对着它时才显示自定义名字 */
    override fun canRenderName(npc: EntityGunnerNpc): Boolean =
        super.canRenderName(npc) && (npc.alwaysRenderNameTagForRender || npc === renderManager.pointedEntity)

    override fun getEntityTexture(npc: EntityGunnerNpc): ResourceLocation = npc.skin

    private class AvatarRenderer(manager: RenderManager, slim: Boolean) : RenderPlayer(manager, slim) {
        init {
            val index = layerRenderers.indexOfFirst { it.javaClass === LayerBipedArmor::class.java }
            if (index >= 0) {
                @Suppress("UNCHECKED_CAST")
                layerRenderers[index] = ArmorLayer(this) as LayerRenderer<AbstractClientPlayer>
            }
        }

        override fun canRenderName(player: AbstractClientPlayer): Boolean = false
    }

    /** Forge 每帧都会用 String.format 拼出每件盔甲的贴图路径；原版盔甲的贴图只由材质、位置和图层决定，所以记住结果 */
    private class ArmorLayer(renderer: RenderLivingBase<*>) : LayerBipedArmor(renderer) {
        private val textures = HashMap<ItemArmor, Array<ResourceLocation?>>()

        override fun getArmorResource(entity: Entity, stack: ItemStack, slot: EntityEquipmentSlot, type: String?): ResourceLocation {
            val item = stack.item
            if (item.javaClass !== ItemArmor::class.java || (type != null && type != OVERLAY)) {
                return super.getArmorResource(entity, stack, slot, type)
            }
            val known = textures.getOrPut(item as ItemArmor) { arrayOfNulls(2) }
            val index = if (type == null) 0 else 1
            return known[index] ?: super.getArmorResource(entity, stack, slot, type).also { known[index] = it }
        }

        private companion object {
            const val OVERLAY: String = "overlay"
        }
    }
}
