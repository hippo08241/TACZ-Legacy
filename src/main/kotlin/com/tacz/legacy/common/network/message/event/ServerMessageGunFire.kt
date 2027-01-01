package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.api.event.GunFireEvent
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext
import net.minecraftforge.fml.relauncher.Side

/**
 * S2C: 广播单次击发事件（Burst 下每发都触发，与 [ServerMessageGunShoot] 不同）。
 * 与上游 TACZ ServerMessageGunFire 行为一致。
 */
public class ServerMessageGunFire() : IMessage {
    private var entityId: Int = 0
    private var gunItemStack: ItemStack = ItemStack.EMPTY

    public constructor(entityId: Int, gunItemStack: ItemStack) : this() {
        this.entityId = entityId
        this.gunItemStack = gunItemStack
    }

    override fun fromBytes(buf: ByteBuf) {
        entityId = buf.readInt()
        gunItemStack = ByteBufUtils.readItemStack(buf)
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(entityId)
        ByteBufUtils.writeItemStack(buf, gunItemStack)
    }

    public class Handler : IMessageHandler<ServerMessageGunFire, IMessage?> {
        override fun onMessage(message: ServerMessageGunFire, ctx: MessageContext): IMessage? {
            val mc = Minecraft.getMinecraft()
            mc.addScheduledTask {
                val world = mc.world ?: return@addScheduledTask
                val entity = world.getEntityByID(message.entityId)
                if (entity is EntityLivingBase) {
                    if (entity == mc.player) {
                        return@addScheduledTask
                    }
                    MinecraftForge.EVENT_BUS.post(GunFireEvent(entity, message.gunItemStack, Side.CLIENT))
                    val shown = com.tacz.legacy.addon.npc.client.NpcAvatars.shown(entity)
                    // 其他玩家开火：记录时间戳，第三人称下其手中枪口显示火焰
                    com.tacz.legacy.client.model.functional.MuzzleFlashRender.onEntityShoot(shown)
                    com.tacz.legacy.client.particle.ThirdPersonMuzzleParticleManager.onShoot(shown, message.gunItemStack)
                }
            }
            return null
        }
    }
}
