package com.tacz.legacy.common.event

import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.entity.BulletHitboxHelper
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.PlayerEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import net.minecraftforge.fml.relauncher.Side

/** 记录玩家命中箱供延迟补偿使用（上游 HitboxHelperEvent）。 */
internal object BulletHitboxEvents {
    @SubscribeEvent
    fun onPlayerTick(event: TickEvent.PlayerTickEvent) {
        if (!LegacyConfigManager.common.serverHitboxLatencyFix) {
            return
        }
        if (event.side == Side.SERVER && event.phase == TickEvent.Phase.END) {
            BulletHitboxHelper.onPlayerTick(event.player)
        }
    }

    @SubscribeEvent(receiveCanceled = true)
    fun onPlayerLoggedOut(event: PlayerEvent.PlayerLoggedOutEvent) {
        BulletHitboxHelper.onPlayerLoggedOut(event.player)
    }
}
