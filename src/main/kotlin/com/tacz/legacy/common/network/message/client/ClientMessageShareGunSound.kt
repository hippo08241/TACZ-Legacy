package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.addon.tweaks.SharedGunSounds
import com.tacz.legacy.api.DefaultAssets
import io.netty.buffer.ByteBuf
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/** C2S: 让附近的玩家也听到自己的枪发出的声音（附加内容：操作调整） */
public class ClientMessageShareGunSound(
    private var sound: ResourceLocation,
    private var volume: Float,
    private var pitch: Float,
    private var distance: Int,
) : IMessage, IMessageHandler<ClientMessageShareGunSound, IMessage?> {
    public constructor() : this(DefaultAssets.DEFAULT_GUN_ID, 1f, 1f, 0)

    override fun fromBytes(buf: ByteBuf) {
        sound = ResourceLocation(ByteBufUtils.readUTF8String(buf))
        volume = buf.readFloat()
        pitch = buf.readFloat()
        distance = buf.readInt()
    }

    override fun toBytes(buf: ByteBuf) {
        ByteBufUtils.writeUTF8String(buf, sound.toString())
        buf.writeFloat(volume)
        buf.writeFloat(pitch)
        buf.writeInt(distance)
    }

    override fun onMessage(message: ClientMessageShareGunSound, ctx: MessageContext): IMessage? {
        val player = ctx.serverHandler.player
        player.serverWorld.addScheduledTask {
            SharedGunSounds.broadcast(player, message.sound, message.volume, message.pitch, message.distance)
        }
        return null
    }
}
