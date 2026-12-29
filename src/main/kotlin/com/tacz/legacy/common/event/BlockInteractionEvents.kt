package com.tacz.legacy.common.event

import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.block.DisplayGridBlock
import com.tacz.legacy.common.block.LegacyAmmoStorageBlock
import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import com.tacz.legacy.common.block.LegacyTargetBlock
import com.tacz.legacy.common.entity.EntityKineticBullet
import com.tacz.legacy.common.item.GunPegboardItem
import net.minecraft.block.BlockCauldron
import net.minecraft.stats.StatList
import net.minecraft.util.EnumActionResult
import net.minecraft.util.EnumHand
import net.minecraft.util.math.RayTraceResult
import net.minecraftforge.event.entity.ProjectileImpactEvent
import net.minecraftforge.event.entity.player.PlayerInteractEvent
import net.minecraftforge.fml.common.eventhandler.Event
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/**
 * 方块自身的回调处理不到的交互：展示柜和洞洞板左键取出物品（上游 GunDisplayCaseInteractionEvent /
 * GunPegboardInteractionEvent，客户端与服务端都取消破坏，实际取出只在服务端执行）、潜行右键、投射物命中标靶。
 */
internal object BlockInteractionEvents {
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

    /**
     * 潜行时手里有物品，原版会跳过方块交互；下面两种情况仍要交给方块处理：
     * - 主手为空、副手拿着物品时切换展示柜的锁定（上游 1.2.0-hotfix2）
     * - 拿着弹药盒右键弹药储存箱，把弹药倒进去（上游 AmmoStorageInteractionEvent）
     */
    @SubscribeEvent
    fun onSneakRightClickBlock(event: PlayerInteractEvent.RightClickBlock) {
        val player = event.entityPlayer ?: return
        if (event.hand != EnumHand.MAIN_HAND || !player.isSneaking || event.useBlock != Event.Result.DEFAULT) {
            return
        }
        val held = player.heldItemMainhand
        val handledByBlock = when (event.world.getBlockState(event.pos).block) {
            is LegacyGunDisplayCaseBlock -> held.isEmpty
            is LegacyAmmoStorageBlock -> held.item is IAmmoBox
            else -> false
        }
        if (handledByBlock) {
            event.useBlock = Event.Result.ALLOW
        }
    }

    /** 箭、雪球、鸡蛋等投射物命中标靶。子弹也会发出这个事件，但它自己处理命中（还要显示伤害和距离），这里跳过 */
    @SubscribeEvent
    fun onProjectileImpact(event: ProjectileImpactEvent) {
        val hit = event.rayTraceResult ?: return
        if (hit.typeOfHit != RayTraceResult.Type.BLOCK || event.entity is EntityKineticBullet) {
            return
        }
        val world = event.entity.world
        val state = world.getBlockState(hit.blockPos)
        (state.block as? LegacyTargetBlock)?.onProjectileHit(world, hit.blockPos, state, hit)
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
