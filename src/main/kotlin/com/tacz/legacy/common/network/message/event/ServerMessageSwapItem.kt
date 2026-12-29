package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.api.client.event.SwapItemWithOffHand
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * S2C: 玩家按 F 交换了主副手物品（上游 ServerMessageSwapItem）。
 * 两把同型号的枪互换时，客户端只看枪的 ID 分辨不出来，靠它触发切枪动作。
 */
public class ServerMessageSwapItem : IMessage {
    override fun fromBytes(buf: ByteBuf): Unit = Unit

    override fun toBytes(buf: ByteBuf): Unit = Unit

    public class Handler : IMessageHandler<ServerMessageSwapItem, IMessage?> {
        override fun onMessage(message: ServerMessageSwapItem, ctx: MessageContext): IMessage? {
            Minecraft.getMinecraft().addScheduledTask { MinecraftForge.EVENT_BUS.post(SwapItemWithOffHand()) }
            return null
        }
    }
}
