package com.tacz.legacy.common.event

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import net.minecraftforge.event.entity.player.PlayerInteractEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/** 展示柜左键取出物品（上游 GunDisplayCaseInteractionEvent.onLeftClickBlock）。客户端与服务端都取消破坏，实际取出只在服务端执行。 */
internal object GunDisplayCaseEvents {
    @SubscribeEvent
    fun onLeftClickBlock(event: PlayerInteractEvent.LeftClickBlock) {
        val player = event.entityPlayer ?: return
        if (player.heldItemMainhand.item is IGun) {
            return
        }
        val world = event.world
        val pos = event.pos
        val state = world.getBlockState(pos)
        val block = state.block as? LegacyGunDisplayCaseBlock ?: return
        val hit = event.hitVec ?: return
        if (block.takeItem(world, pos, state, player, hit.x - pos.x, hit.y - pos.y, hit.z - pos.z)) {
            event.isCanceled = true
        }
    }
}
