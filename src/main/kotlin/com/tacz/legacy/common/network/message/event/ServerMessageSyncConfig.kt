package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.common.config.LegacyConfigManager
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * S2C: 서버 설정(tacz-server.cfg) 동기화. 원작은 Forge 1.20의 SERVER 설정 자동 동기화(SyncConfig)를 쓰지만
 * 1.12의 Configuration에는 그런 기능이 없어서 직접 보낸다. 내용은 서버 스레드에서 미리 바이트로 만들어 둔다.
 */
public class ServerMessageSyncConfig() : IMessage {
    private var payload: ByteArray = ByteArray(0)

    internal constructor(payload: ByteArray) : this() {
        this.payload = payload
    }

    override fun fromBytes(buf: ByteBuf) {
        val length = ByteBufUtils.readVarInt(buf, 5)
        payload = ByteArray(length).also { buf.readBytes(it) }
    }

    override fun toBytes(buf: ByteBuf) {
        ByteBufUtils.writeVarInt(buf, payload.size, 5)
        buf.writeBytes(payload)
    }

    public class Handler : IMessageHandler<ServerMessageSyncConfig, IMessage?> {
        override fun onMessage(message: ServerMessageSyncConfig, ctx: MessageContext): IMessage? {
            val values = LegacyConfigManager.decodeServerConfig(message.payload)
            val mc = Minecraft.getMinecraft()
            mc.addScheduledTask {
                // 싱글플레이·LAN 호스트는 통합 서버와 같은 설정 객체를 쓰므로 덮어쓰지 않는다
                if (!mc.isIntegratedServerRunning) {
                    LegacyConfigManager.applyRemoteServerConfig(values.server, values.addons)
                }
            }
            return null
        }
    }
}
