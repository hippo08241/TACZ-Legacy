package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.api.entity.IGunOperator
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraft.entity.EntityLivingBase
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * S2C: 其他实体的瞄准进度（上游用实体同步数据 getSynAimingProgress 同步）。
 * 让旁观者看到对方举枪瞄准的第三人称姿势。本地玩家自己的进度由客户端计算，忽略此消息。
 */
public class ServerMessageSyncAimingProgress() : IMessage {
    private var entityId: Int = 0
    private var aimingProgress: Float = 0f
    private var isAiming: Boolean = false

    public constructor(entityId: Int, aimingProgress: Float, isAiming: Boolean) : this() {
        this.entityId = entityId
        this.aimingProgress = aimingProgress
        this.isAiming = isAiming
    }

    override fun fromBytes(buf: ByteBuf) {
        entityId = buf.readInt()
        aimingProgress = buf.readFloat()
        isAiming = buf.readBoolean()
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(entityId)
        buf.writeFloat(aimingProgress)
        buf.writeBoolean(isAiming)
    }

    public class Handler : IMessageHandler<ServerMessageSyncAimingProgress, IMessage?> {
        override fun onMessage(message: ServerMessageSyncAimingProgress, ctx: MessageContext): IMessage? {
            val mc = Minecraft.getMinecraft()
            mc.addScheduledTask {
                val world = mc.world ?: return@addScheduledTask
                val entity = world.getEntityByID(message.entityId) as? EntityLivingBase ?: return@addScheduledTask
                if (entity === mc.player) return@addScheduledTask
                val holder = IGunOperator.fromLivingEntity(entity).getDataHolder()
                holder.prevAimingProgress = holder.aimingProgress
                holder.aimingProgress = message.aimingProgress.coerceIn(0f, 1f)
                holder.isAiming = message.isAiming
            }
            return null
        }
    }
}
