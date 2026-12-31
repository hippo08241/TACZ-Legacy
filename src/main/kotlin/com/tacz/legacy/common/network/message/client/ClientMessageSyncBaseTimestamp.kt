package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.common.network.BaseTimestampSync
import io.netty.buffer.ByteBuf
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * C2S: 客户端确认已更新 baseTimestamp，服务端在收到此确认后再更新自己的 baseTimestamp。
 * 与上游 TACZ ClientMessageSyncBaseTimestamp 行为一致。
 */
public class ClientMessageSyncBaseTimestamp() : IMessage, IMessageHandler<ClientMessageSyncBaseTimestamp, IMessage?> {
    private var id: Int = 0

    public constructor(id: Int) : this() {
        this.id = id
    }

    override fun fromBytes(buf: ByteBuf) {
        id = buf.readInt()
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(id)
    }

    override fun onMessage(message: ClientMessageSyncBaseTimestamp, ctx: MessageContext): IMessage? {
        val player: EntityPlayerMP = ctx.serverHandler.player
        val receiveTimestamp = GunTime.nowMillis()
        player.serverWorld.addScheduledTask { BaseTimestampSync.onReply(player, message.id, receiveTimestamp) }
        return null
    }
}
