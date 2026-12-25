package com.tacz.legacy.common.config

import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageSyncConfig
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraftforge.fml.common.FMLCommonHandler
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.PlayerEvent

/** 서버 설정을 클라이언트로 보내는 시점: 접속할 때와 설정이 바뀌었을 때(/tacz reload, /tacz config, 호스트의 설정 화면) */
internal object ServerConfigSync {
    @SubscribeEvent
    fun onPlayerLoggedIn(event: PlayerEvent.PlayerLoggedInEvent) {
        val player = event.player as? EntityPlayerMP ?: return
        TACZNetworkHandler.sendToPlayer(ServerMessageSyncConfig(LegacyConfigManager.encodeServerConfig()), player)
    }

    /** 실행 중인 서버가 있으면 서버 스레드에서 접속한 모든 플레이어에게 보낸다 */
    internal fun broadcast() {
        val server = FMLCommonHandler.instance().minecraftServerInstance ?: return
        server.addScheduledTask {
            TACZNetworkHandler.CHANNEL.sendToAll(ServerMessageSyncConfig(LegacyConfigManager.encodeServerConfig()))
        }
    }
}
