package com.tacz.legacy.common

import com.tacz.legacy.addon.mobgun.MobGuns
import com.tacz.legacy.addon.npc.EntityGunnerNpc
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.network.BaseTimestampSync
import com.tacz.legacy.common.network.TACZNetworkHandler
import net.minecraft.entity.EntityLiving
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.EntityPlayerMP
import com.tacz.legacy.common.entity.shooter.BurstFireTaskScheduler
import com.tacz.legacy.common.entity.shooter.LivingEntityDrawGun
import net.minecraftforge.event.entity.EntityJoinWorldEvent
import net.minecraftforge.event.entity.living.LivingEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import java.util.function.Supplier

/**
 * 每 tick 驱动所有 EntityLivingBase 上的枪械子系统更新。
 * 注册到 Forge EVENT_BUS。
 */
internal object ShooterTickHandler {

    /**
     * 每个服务端 tick 驱动 BurstFireTaskScheduler 中的周期任务。
     * 与上游 TACZ ServerTickEvent → CycleTaskHelper.tick() 行为一致。
     */
    @SubscribeEvent
    fun onServerTick(event: TickEvent.ServerTickEvent) {
        BurstFireTaskScheduler.tick()
    }

    /**
     * 玩家加入世界时发起 baseTimestamp 同步握手。
     * 与上游 TACZ SyncBaseTimestamp.onPlayerJoinWorld 行为一致。
     */
    @SubscribeEvent
    fun onEntityJoinWorld(event: EntityJoinWorldEvent) {
        val entity = event.entity
        if (entity is EntityPlayerMP && !event.world.isRemote) {
            BaseTimestampSync.start(entity)
        }
    }

    @SubscribeEvent
    fun onLivingTick(event: LivingEvent.LivingUpdateEvent) {
        val entity: EntityLivingBase = event.entityLiving ?: return
        // 只在服务端 tick
        if (entity.world.isRemote) return

        val operator = IGunOperator.fromLivingEntity(entity)
        val holder = operator.getDataHolder()

        // 重量与 movement_speed 带来的移速修正；不持枪时会移除
        com.tacz.legacy.common.entity.shooter.LivingEntitySpeedModifier.update(entity, holder)

        // 仅在手持枪械时 tick 子系统
        val mainHand = entity.heldItemMainhand
        if (mainHand.isEmpty || mainHand.item !is IGun) {
            // 非持枪：如果之前有持枪状态需要清理
            if (holder.currentGunItem != null) {
                operator.holster()
            }
            syncAimingProgress(entity, holder)
            return
        }

        val signature = LivingEntityDrawGun.gunSignature(entity, mainHand)
        if (holder.currentGunItem == null || holder.drawnGunSignature != signature) {
            operator.draw(Supplier { entity.heldItemMainhand })
        }

        operator.tick()
        if (entity is EntityLiving) {
            MobGuns.tick(entity, holder)
        }
        syncAimingProgress(entity, holder)
    }

    /** 开始追踪某个玩家时补发当前瞄准进度（上游实体同步数据在开始追踪时会整体发送） */
    @SubscribeEvent
    fun onStartTracking(event: net.minecraftforge.event.entity.player.PlayerEvent.StartTracking) {
        val target = (event.target as? EntityLivingBase)?.takeIf(::showsAiming) ?: return
        val tracker = event.entityPlayer as? net.minecraft.entity.player.EntityPlayerMP ?: return
        val holder = IGunOperator.fromLivingEntity(target).getDataHolder()
        if (holder.aimingProgress <= 0f) return
        TACZNetworkHandler.sendToPlayer(
            com.tacz.legacy.common.network.message.event.ServerMessageSyncAimingProgress(target.entityId, holder.aimingProgress, holder.isAiming),
            tracker,
        )
    }

    /** 用玩家模型画出来的实体才需要举枪姿势 */
    private fun showsAiming(entity: EntityLivingBase): Boolean = entity is EntityPlayer || entity is EntityGunnerNpc

    /** 瞄准进度变化时同步给旁观者（上游实体同步数据），用于第三人称举枪姿势 */
    private fun syncAimingProgress(entity: EntityLivingBase, holder: com.tacz.legacy.common.entity.shooter.ShooterDataHolder) {
        if (!showsAiming(entity)) return
        val progress = holder.aimingProgress
        if (progress == holder.lastSyncedAimingProgress) return
        holder.lastSyncedAimingProgress = progress
        TACZNetworkHandler.sendToTrackingEntity(
            com.tacz.legacy.common.network.message.event.ServerMessageSyncAimingProgress(entity.entityId, progress, holder.isAiming),
            entity,
        )
    }
}
