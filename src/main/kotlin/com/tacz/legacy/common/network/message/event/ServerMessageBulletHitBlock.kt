package com.tacz.legacy.common.network.message.event

import io.netty.buffer.ByteBuf
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraft.client.Minecraft
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.BlockPos
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * 子弹击中方块时由服务端广播，客户端据此生成弹孔、方块碎屑粒子与击中音效。
 * 对应上游 TACZ 在 onHitBlock 中发送的 BulletHoleOption 粒子。
 */
public class ServerMessageBulletHitBlock() : IMessage {
    private var blockPos: BlockPos = BlockPos.ORIGIN
    private var sideIndex: Int = 0
    private var hitX: Double = 0.0
    private var hitY: Double = 0.0
    private var hitZ: Double = 0.0
    /** 上游 1.2.0：客户端按弹药/枪显示决定碎屑数量、额外粒子、弹孔开关与颜色 */
    private var ammoId: String = ""
    private var gunId: String = ""
    private var gunDisplayId: String = ""
    private var incendiary: Boolean = false

    public constructor(
        blockPos: BlockPos,
        side: EnumFacing,
        hitX: Double,
        hitY: Double,
        hitZ: Double,
        ammoId: String = "",
        gunId: String = "",
        gunDisplayId: String = "",
        incendiary: Boolean = false,
    ) : this() {
        this.blockPos = blockPos
        this.sideIndex = side.index
        this.hitX = hitX
        this.hitY = hitY
        this.hitZ = hitZ
        this.ammoId = ammoId
        this.gunId = gunId
        this.gunDisplayId = gunDisplayId
        this.incendiary = incendiary
    }

    override fun fromBytes(buf: ByteBuf) {
        blockPos = BlockPos.fromLong(buf.readLong())
        sideIndex = buf.readByte().toInt()
        hitX = buf.readDouble()
        hitY = buf.readDouble()
        hitZ = buf.readDouble()
        ammoId = ByteBufUtils.readUTF8String(buf)
        gunId = ByteBufUtils.readUTF8String(buf)
        gunDisplayId = ByteBufUtils.readUTF8String(buf)
        incendiary = buf.readBoolean()
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeLong(blockPos.toLong())
        buf.writeByte(sideIndex)
        buf.writeDouble(hitX)
        buf.writeDouble(hitY)
        buf.writeDouble(hitZ)
        ByteBufUtils.writeUTF8String(buf, ammoId)
        ByteBufUtils.writeUTF8String(buf, gunId)
        ByteBufUtils.writeUTF8String(buf, gunDisplayId)
        buf.writeBoolean(incendiary)
    }

    internal fun isValid(): Boolean = sideIndex in EnumFacing.VALUES.indices && hitX.isFinite() && hitY.isFinite() && hitZ.isFinite()

    public class Handler : IMessageHandler<ServerMessageBulletHitBlock, IMessage?> {
        override fun onMessage(message: ServerMessageBulletHitBlock, ctx: MessageContext): IMessage? {
            // 坏掉的坐标会留下画不对的弹孔和粒子
            if (!message.isValid()) {
                return null
            }
            Minecraft.getMinecraft().addScheduledTask {
                val world = Minecraft.getMinecraft().world ?: return@addScheduledTask
                com.tacz.legacy.client.particle.HitBlockEffectHandler.handle(
                    world,
                    net.minecraft.util.math.Vec3d(message.hitX, message.hitY, message.hitZ),
                    EnumFacing.byIndex(message.sideIndex),
                    message.blockPos,
                    message.ammoId,
                    message.gunId,
                    message.gunDisplayId,
                    message.incendiary,
                )
            }
            return null
        }
    }
}
