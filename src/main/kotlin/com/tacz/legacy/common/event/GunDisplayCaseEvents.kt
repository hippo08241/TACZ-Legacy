package com.tacz.legacy.common.event

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.block.DisplayGridBlock
import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import com.tacz.legacy.common.item.GunPegboardItem
import net.minecraft.block.BlockCauldron
import net.minecraft.stats.StatList
import net.minecraft.util.EnumActionResult
import net.minecraft.util.EnumHand
import net.minecraftforge.event.entity.player.PlayerInteractEvent
import net.minecraftforge.fml.common.eventhandler.Event
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/** 展示柜/洞洞板左键取出物品（上游 GunDisplayCaseInteractionEvent / GunPegboardInteractionEvent）。客户端与服务端都取消破坏，实际取出只在服务端执行。 */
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
        val block = state.block as? DisplayGridBlock ?: return
        val hit = event.hitVec ?: return
        if (block.takeItem(world, pos, state, player, hit.x - pos.x, hit.y - pos.y, hit.z - pos.z)) {
            event.isCanceled = true
        }
    }

    /** 上游 1.2.0-hotfix2：潜行且主手为空时，即使副手拿着物品（原版会跳过方块交互）也能切换展示柜的锁定 */
    @SubscribeEvent
    fun onSneakRightClickCase(event: PlayerInteractEvent.RightClickBlock) {
        val player = event.entityPlayer ?: return
        if (event.hand != EnumHand.MAIN_HAND || !player.isSneaking || !player.heldItemMainhand.isEmpty || event.useBlock != Event.Result.DEFAULT) {
            return
        }
        if (event.world.getBlockState(event.pos).block is LegacyGunDisplayCaseBlock) {
            event.useBlock = Event.Result.ALLOW
        }
    }

    /** 拿着染色洞洞板右键有水的炼药锅：洗掉颜色并消耗一格水（与原版皮革盔甲相同） */
    @SubscribeEvent
    fun onRightClickBlock(event: PlayerInteractEvent.RightClickBlock) {
        val stack = event.itemStack
        if (stack.item !is GunPegboardItem || !GunPegboardItem.hasColor(stack)) {
            return
        }
        val world = event.world
        val state = world.getBlockState(event.pos)
        val cauldron = state.block as? BlockCauldron ?: return
        val level = state.getValue(BlockCauldron.LEVEL)
        if (level <= 0) {
            return
        }
        event.isCanceled = true
        event.cancellationResult = EnumActionResult.SUCCESS
        if (!world.isRemote) {
            GunPegboardItem.setColor(stack, -1)
            cauldron.setWaterLevel(world, event.pos, state, level - 1)
            event.entityPlayer.addStat(StatList.ARMOR_CLEANED)
        }
    }
}
