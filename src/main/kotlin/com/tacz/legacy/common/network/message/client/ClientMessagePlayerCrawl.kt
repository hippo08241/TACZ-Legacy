package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.api.entity.IGunOperator
import io.netty.buffer.ByteBuf
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * C2S: 趴下/站起请求（与上游 ClientMessagePlayerCrawl 一致）。
 */
public class ClientMessagePlayerCrawl() : IMessage, IMessageHandler<ClientMessagePlayerCrawl, IMessage?> {
    private var isCrawl: Boolean = false

    public constructor(isCrawl: Boolean) : this() {
        this.isCrawl = isCrawl
    }

    override fun fromBytes(buf: ByteBuf) {
        isCrawl = buf.readBoolean()
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeBoolean(isCrawl)
    }

    override fun onMessage(message: ClientMessagePlayerCrawl, ctx: MessageContext): IMessage? {
        val player: EntityPlayerMP = ctx.serverHandler.player
        player.serverWorld.addScheduledTask {
            IGunOperator.fromLivingEntity(player).crawl(message.isCrawl)
        }
        return null
    }
}
