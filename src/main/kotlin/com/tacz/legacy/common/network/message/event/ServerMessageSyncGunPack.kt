package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.resource.TACZClientPackSync
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZPackSyncCodec
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * S2C: 枪包逻辑数据同步（上游 ServerMessageSyncGunPack）。
 * 内容是服务器线程上预先压缩好的条目原文；客户端在网络线程解码并重放，再到主线程替换快照。
 */
public class ServerMessageSyncGunPack() : IMessage {
    private var payload: ByteArray = ByteArray(0)

    internal constructor(payload: ByteArray) : this() {
        this.payload = payload
    }

    override fun fromBytes(buf: ByteBuf) {
        val length = ByteBufUtils.readVarInt(buf, 5)
        require(length in 0..MAX_PAYLOAD_BYTES) { "Gun pack sync payload too large: $length" }
        payload = ByteArray(length).also { buf.readBytes(it) }
    }

    override fun toBytes(buf: ByteBuf) {
        ByteBufUtils.writeVarInt(buf, payload.size, 5)
        buf.writeBytes(payload)
    }

    public class Handler : IMessageHandler<ServerMessageSyncGunPack, IMessage?> {
        override fun onMessage(message: ServerMessageSyncGunPack, ctx: MessageContext): IMessage? {
            val mc = Minecraft.getMinecraft()
            // 单人游戏·局域网主机与内置服务器共用快照
            if (mc.isIntegratedServerRunning) {
                return null
            }
            val remote = try {
                TACZGunPackRuntimeRegistry.buildRemoteData(TACZPackSyncCodec.decode(message.payload))
            } catch (throwable: Throwable) {
                TACZLegacy.logger.error("[GunPackSync] Failed to read gun pack data from the server; keeping local data.", throwable)
                return null
            }
            mc.addScheduledTask {
                if (!mc.isIntegratedServerRunning) {
                    TACZClientPackSync.apply(remote, message.payload.size)
                }
            }
            return null
        }
    }

    private companion object {
        private const val MAX_PAYLOAD_BYTES: Int = 32 * 1024 * 1024
    }
}
