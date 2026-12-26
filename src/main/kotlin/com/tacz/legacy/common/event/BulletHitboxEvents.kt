package com.tacz.legacy.common.event

import com.tacz.legacy.common.entity.BulletHitboxHelper
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.PlayerEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import net.minecraftforge.fml.relauncher.Side

/**
 * 记录玩家位置与命中箱（上游 HitboxHelperEvent）。延迟补偿用命中箱，判断射手是否在移动用位置差；
 * 上游只在开启延迟补偿时记录，导致关闭后服务端玩家永远被当成静止，这里始终记录。
 */
internal object BulletHitboxEvents {
    @SubscribeEvent
    fun onPlayerTick(event: TickEvent.PlayerTickEvent) {
        if (event.side == Side.SERVER && event.phase == TickEvent.Phase.END) {
            BulletHitboxHelper.onPlayerTick(event.player)
        }
    }

    @SubscribeEvent(receiveCanceled = true)
    fun onPlayerLoggedOut(event: PlayerEvent.PlayerLoggedOutEvent) {
        BulletHitboxHelper.onPlayerLoggedOut(event.player)
    }
}
