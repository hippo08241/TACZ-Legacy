package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.addon.durability.DurabilityEvents
import io.netty.buffer.ByteBuf
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * C2S: 开始排除手里那把枪的卡弹（附加内容：耐久）。
 *
 * @param durationMs 需要的时间，由客户端的检视动画长度决定；服务端没有动画数据，只限制范围
 */
public class ClientMessageClearJam(private var durationMs: Int) : IMessage, IMessageHandler<ClientMessageClearJam, IMessage?> {
    public constructor() : this(0)

    override fun fromBytes(buf: ByteBuf) {
        durationMs = buf.readInt()
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(durationMs)
    }

    override fun onMessage(message: ClientMessageClearJam, ctx: MessageContext): IMessage? {
        val player = ctx.serverHandler.player
        player.serverWorld.addScheduledTask { DurabilityEvents.startClearing(player, message.durationMs) }
        return null
    }
}
