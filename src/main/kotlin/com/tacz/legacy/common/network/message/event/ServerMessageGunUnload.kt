package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.sound.GunSoundPlayManager
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.sound.SoundManager
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import com.tacz.legacy.client.resource.pojo.display.SoundData
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * S2C: 卸弹成功，客户端播放卸弹音效（与上游 ServerMessageGunUnload 一致）。
 * 枪包没有为枪械定义 unload 音效时，使用通用的部件拆卸音效。
 */
public class ServerMessageGunUnload() : IMessage {
    private var gunId: String = ""
    private var gunDisplayId: String = ""

    public constructor(gunId: ResourceLocation, gunDisplayId: ResourceLocation) : this() {
        this.gunId = gunId.toString()
        this.gunDisplayId = gunDisplayId.toString()
    }

    override fun fromBytes(buf: ByteBuf) {
        gunId = ByteBufUtils.readUTF8String(buf)
        gunDisplayId = ByteBufUtils.readUTF8String(buf)
    }

    override fun toBytes(buf: ByteBuf) {
        ByteBufUtils.writeUTF8String(buf, gunId)
        ByteBufUtils.writeUTF8String(buf, gunDisplayId)
    }

    public class Handler : IMessageHandler<ServerMessageGunUnload, IMessage?> {
        override fun onMessage(message: ServerMessageGunUnload, ctx: MessageContext): IMessage? {
            val mc = Minecraft.getMinecraft()
            mc.addScheduledTask {
                val player = mc.player ?: return@addScheduledTask
                val display = TACZClientAssetManager.getGunDisplayInstance(ResourceLocation(message.gunDisplayId))
                val sound = display?.getSoundData(SoundManager.UNLOAD_SOUND) ?: DEFAULT_UNLOAD_SOUND
                val random = player.world.rand
                GunSoundPlayManager.playNetworkSound(
                    player,
                    sound.sound,
                    sound.resolveVolume(random, 1.0f),
                    sound.resolvePitch(random, 1.0f),
                    LegacyConfigManager.common.defaultGunOtherSoundDistance,
                )
            }
            return null
        }
    }

    private companion object {
        private val DEFAULT_UNLOAD_SOUND = SoundData.of(ResourceLocation("tacz", "attachments/attachment_general_uninstall"))
    }
}
