package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.client.sound.GunSoundPlayManager
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/** S2C: 别的玩家的枪发出的声音，由 ClientMessageShareGunSound 转发 */
public class ServerMessageSharedGunSound(
    private var entityId: Int,
    private var sound: ResourceLocation,
    private var volume: Float,
    private var pitch: Float,
    private var distance: Int,
) : IMessage {
    public constructor() : this(0, DefaultAssets.DEFAULT_GUN_ID, 1f, 1f, 0)

    override fun fromBytes(buf: ByteBuf) {
        entityId = buf.readInt()
        sound = ResourceLocation(ByteBufUtils.readUTF8String(buf))
        volume = buf.readFloat()
        pitch = buf.readFloat()
        distance = buf.readInt()
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(entityId)
        ByteBufUtils.writeUTF8String(buf, sound.toString())
        buf.writeFloat(volume)
        buf.writeFloat(pitch)
        buf.writeInt(distance)
    }

    public class Handler : IMessageHandler<ServerMessageSharedGunSound, IMessage?> {
        override fun onMessage(message: ServerMessageSharedGunSound, ctx: MessageContext): IMessage? {
            val mc = Minecraft.getMinecraft()
            mc.addScheduledTask {
                val entity = mc.world?.getEntityByID(message.entityId) ?: return@addScheduledTask
                GunSoundPlayManager.playNetworkSound(entity, message.sound, message.volume, message.pitch, message.distance)
            }
            return null
        }
    }
}
