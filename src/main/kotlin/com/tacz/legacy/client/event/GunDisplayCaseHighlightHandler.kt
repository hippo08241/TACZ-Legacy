package com.tacz.legacy.client.event

import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderGlobal
import net.minecraft.util.math.RayTraceResult
import net.minecraftforge.client.event.DrawBlockHighlightEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/** 解锁的展示柜只高亮准星所指的展示格，而不是整个方块（上游 GunDisplayCaseHighlightEvent）。 */
internal object GunDisplayCaseHighlightHandler {
    @SubscribeEvent
    fun onDrawHighlight(event: DrawBlockHighlightEvent) {
        val target = event.target ?: return
        if (target.typeOfHit != RayTraceResult.Type.BLOCK) {
            return
        }
        val player = event.player
        val world = player.world
        val pos = target.blockPos
        val state = world.getBlockState(pos)
        if (state.block !is LegacyGunDisplayCaseBlock || state.getValue(LegacyGunDisplayCaseBlock.LOCKED)) {
            return
        }
        val hit = target.hitVec
        val slot = LegacyGunDisplayCaseBlock.slotAt(state, hit.x - pos.x, hit.y - pos.y, hit.z - pos.z)
        if (slot < 0) {
            return
        }
        event.isCanceled = true
        val partial = event.partialTicks.toDouble()
        val dx = player.lastTickPosX + (player.posX - player.lastTickPosX) * partial
        val dy = player.lastTickPosY + (player.posY - player.lastTickPosY) * partial
        val dz = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * partial
        val box = LegacyGunDisplayCaseBlock.slotBox(state, slot).offset(pos).offset(-dx, -dy, -dz)
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO)
        GlStateManager.glLineWidth(2.0f)
        GlStateManager.disableTexture2D()
        GlStateManager.depthMask(false)
        RenderGlobal.drawSelectionBoundingBox(box, 0.0f, 0.0f, 0.0f, 0.4f)
        GlStateManager.depthMask(true)
        GlStateManager.enableTexture2D()
        GlStateManager.disableBlend()
    }
}
