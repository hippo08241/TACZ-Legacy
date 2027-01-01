package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.api.entity.IGunOperator
import io.netty.buffer.ByteBuf
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/** C2S: 是否正在倾斜手里的枪（附加内容：操作调整）。设置 BetterGunTilt 打开时倾斜会减小散布 */
public class ClientMessageTiltGun(private var tilting: Boolean) : IMessage, IMessageHandler<ClientMessageTiltGun, IMessage?> {
    public constructor() : this(false)

    override fun fromBytes(buf: ByteBuf) {
        tilting = buf.readBoolean()
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeBoolean(tilting)
    }

    override fun onMessage(message: ClientMessageTiltGun, ctx: MessageContext): IMessage? {
        val player = ctx.serverHandler.player
        player.serverWorld.addScheduledTask { IGunOperator.fromLivingEntity(player).getDataHolder().isTilting = message.tilting }
        return null
    }
}
