package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.foundation.FocusedSmokeRuntime
import com.tacz.legacy.common.entity.shooter.ShotRequestValidation
import io.netty.buffer.ByteBuf
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.network.play.server.SPacketSetSlot
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext
import java.util.function.Supplier

/**
 * C2S: 射击请求（视角、客户端开火时间戳、蓄力进度）。
 */
public class ClientMessagePlayerShoot() : IMessage, IMessageHandler<ClientMessagePlayerShoot, IMessage?> {
    private var pitch: Float = 0f
    private var yaw: Float = 0f
    private var timestamp: Long = 0L
    private var chargeProgress: Float = 0f

    public constructor(pitch: Float, yaw: Float, timestamp: Long, chargeProgress: Float = 0f) : this() {
        this.pitch = pitch
        this.yaw = yaw
        this.timestamp = timestamp
        this.chargeProgress = chargeProgress
    }

    override fun fromBytes(buf: ByteBuf) {
        pitch = buf.readFloat()
        yaw = buf.readFloat()
        timestamp = buf.readLong()
        chargeProgress = buf.readFloat()
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeFloat(pitch)
        buf.writeFloat(yaw)
        buf.writeLong(timestamp)
        buf.writeFloat(chargeProgress)
    }

    override fun onMessage(message: ClientMessagePlayerShoot, ctx: MessageContext): IMessage? {
        val player: EntityPlayerMP = ctx.serverHandler.player
        ctx.serverHandler.player.serverWorld.addScheduledTask {
            val operator = IGunOperator.fromLivingEntity(player)
            val heldGunId = (player.heldItemMainhand.item as? IGun)?.getGunId(player.heldItemMainhand)
            // 视角不是有限值时直接拒绝；与服务端视角偏差过大时改用服务端视角
            val angles = ShotRequestValidation.resolveShotAngles(message.pitch, message.yaw, player.rotationPitch, player.rotationYaw)
            val result = if (angles == null || !message.chargeProgress.isFinite()) {
                com.tacz.legacy.api.entity.ShootResult.UNKNOWN_FAIL
            } else {
                operator.shoot(Supplier { angles[0] }, Supplier { angles[1] }, message.timestamp, message.chargeProgress)
            }
            if (FocusedSmokeRuntime.enabled) {
                TACZLegacy.logger.info(
                    "[FocusedSmoke] SERVER_SHOOT_RESULT gun={} result={} timestamp={} baseTimestamp={} currentGunPresent={}",
                    heldGunId,
                    result,
                    message.timestamp,
                    operator.getDataHolder().baseTimestamp,
                    operator.getDataHolder().currentGunItem != null,
                )
            }
            if (result != com.tacz.legacy.api.entity.ShootResult.SUCCESS) {
                // 服务端拒绝射击时只重发主手那一格（窗口 -2 = 直接写玩家背包槽位），
                // 把客户端可能已经预测改动的枪械 NBT 拉回服务端状态。原来每次失败都重发整个容器。
                val slot = player.inventory.currentItem
                player.connection.sendPacket(SPacketSetSlot(-2, slot, player.inventory.getStackInSlot(slot)))
            }
        }
        return null
    }
}
