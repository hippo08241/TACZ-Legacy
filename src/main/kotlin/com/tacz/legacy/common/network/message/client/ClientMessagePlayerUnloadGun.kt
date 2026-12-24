package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.entity.shooter.LivingEntityUnload
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageGunUnload
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import io.netty.buffer.ByteBuf
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.TextComponentTranslation
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * C2S: 卸弹请求（与上游 ClientMessagePlayerUnloadGun 一致）。
 * 带上快捷栏槽位和枪械 ID，服务端确认玩家手里仍是同一把枪后才卸弹。
 */
public class ClientMessagePlayerUnloadGun() : IMessage, IMessageHandler<ClientMessagePlayerUnloadGun, IMessage?> {
    private var slot: Int = -1
    private var gunId: String = ""

    public constructor(slot: Int, gunId: ResourceLocation) : this() {
        this.slot = slot
        this.gunId = gunId.toString()
    }

    override fun fromBytes(buf: ByteBuf) {
        slot = buf.readInt()
        gunId = ByteBufUtils.readUTF8String(buf).take(MAX_ID_LENGTH)
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(slot)
        ByteBufUtils.writeUTF8String(buf, gunId)
    }

    override fun onMessage(message: ClientMessagePlayerUnloadGun, ctx: MessageContext): IMessage? {
        val player: EntityPlayerMP = ctx.serverHandler.player
        player.serverWorld.addScheduledTask { handle(message, player) }
        return null
    }

    private fun handle(message: ClientMessagePlayerUnloadGun, player: EntityPlayerMP) {
        if (!player.isEntityAlive || player.isSpectator || message.slot !in 0..8 || player.inventory.currentItem != message.slot) {
            showCannotUnload(player)
            return
        }
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun
        if (iGun == null || iGun.getGunId(stack).toString() != message.gunId) {
            showCannotUnload(player)
            return
        }
        val gunId = iGun.getGunId(stack)
        val gunData = GunDataAccessor.getGunData(gunId) ?: run {
            showCannotUnload(player)
            return
        }
        if (!LivingEntityUnload.canUnloadAmmo(iGun, stack, gunData)) {
            player.sendStatusMessage(TextComponentTranslation("message.tacz.unload.unsupported"), true)
            return
        }
        val ammoBefore = LivingEntityUnload.loadedAmmoCount(iGun, stack, gunData)
        if (ammoBefore == 0) {
            player.sendStatusMessage(TextComponentTranslation("message.tacz.unload.no_ammo"), true)
            return
        }
        IGunOperator.fromLivingEntity(player).unloadAmmo()
        player.inventoryContainer.detectAndSendChanges()
        if (LivingEntityUnload.loadedAmmoCount(iGun, stack, gunData) < ammoBefore) {
            val displayId = LegacyRuntimeTooltipSupport.resolveGunDisplayId(stack, iGun) ?: gunId
            TACZNetworkHandler.sendToPlayer(ServerMessageGunUnload(gunId, displayId), player)
        } else {
            showCannotUnload(player)
        }
    }

    private fun showCannotUnload(player: EntityPlayerMP) {
        player.sendStatusMessage(TextComponentTranslation("message.tacz.unload.cannot"), true)
    }

    private companion object {
        private const val MAX_ID_LENGTH: Int = 256
    }
}
