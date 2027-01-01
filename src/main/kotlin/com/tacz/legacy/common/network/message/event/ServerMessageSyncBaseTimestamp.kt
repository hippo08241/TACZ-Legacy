package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.gameplay.LegacyClientShootCoordinator
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessageSyncBaseTimestamp
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * S2C: 服务端要求客户端重新同步 baseTimestamp（由 BaseTimestampSync 发起）。
 * 1. 服务端发 → 客户端在主线程上把当前时间记为新的 baseTimestamp，然后回复 ClientMessageSyncBaseTimestamp
 * 2. 服务端收到回复后记录当前时间为新的 baseTimestamp
 * 这样两侧基准时间几乎同步（差值为回复在路上的时间）。
 *
 * 上游在网络线程上先回复，主线程稍后才更换基准；这之间的射击带着旧基准的时间、却排在回复之后到达，
 * 服务端无法判断。所以这里换好基准再回复：回复之前的射击都用旧基准，之后的都用新基准。
 */
public class ServerMessageSyncBaseTimestamp() : IMessage {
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

    public class Handler : IMessageHandler<ServerMessageSyncBaseTimestamp, IMessage?> {
        override fun onMessage(message: ServerMessageSyncBaseTimestamp, ctx: MessageContext): IMessage? {
            val mc = Minecraft.getMinecraft()
            mc.addScheduledTask {
                val player = mc.player ?: return@addScheduledTask
                val operator = com.tacz.legacy.api.entity.IGunOperator.fromLivingEntity(player)
                val now = GunTime.nowMillis()
                operator.getDataHolder().rebaseTimestamp(now)
                LegacyClientShootCoordinator.resetTiming()
                TACZNetworkHandler.sendToServer(ClientMessageSyncBaseTimestamp(message.id))
                TACZLegacy.logger.debug("Sync client baseTimestamp: {}", now)
            }
            return null
        }
    }
}
