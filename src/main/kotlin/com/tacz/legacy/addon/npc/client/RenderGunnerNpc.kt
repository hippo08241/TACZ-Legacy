package com.tacz.legacy.addon.npc.client

import com.tacz.legacy.addon.npc.EntityGunnerNpc
import net.minecraft.client.entity.AbstractClientPlayer
import net.minecraft.client.renderer.entity.Render
import net.minecraft.client.renderer.entity.RenderManager
import net.minecraft.client.renderer.entity.RenderPlayer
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
        override fun canRenderName(player: AbstractClientPlayer): Boolean = false
    }
}
