package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.common.advancement.TACZCriteria
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.item.VirtualOemAttachment
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageRefreshRefitScreen
import io.netty.buffer.ByteBuf
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext
import net.minecraftforge.items.ItemHandlerHelper

/**
 * C2S: 在改装界面装上一个原厂（OEM）配件，不消耗物品（上游 1.2.0 ClientMessageInstallVirtualAttachment）。
 * 服务端校验该配件确实是这把枪该槽位的原厂配件；换下的普通配件返还给玩家，换下的原厂配件直接消失。
 */
public class ClientMessageInstallVirtualAttachment() : IMessage, IMessageHandler<ClientMessageInstallVirtualAttachment, IMessage?> {
    private var gunSlotIndex: Int = -1
    private var attachmentType: AttachmentType = AttachmentType.NONE
    private var attachmentId: String = ""

    public constructor(gunSlotIndex: Int, attachmentType: AttachmentType, attachmentId: ResourceLocation) : this() {
        this.gunSlotIndex = gunSlotIndex
        this.attachmentType = attachmentType
        this.attachmentId = attachmentId.toString()
    }

    override fun fromBytes(buf: ByteBuf) {
        gunSlotIndex = buf.readInt()
        attachmentType = AttachmentType.values().getOrElse(buf.readInt()) { AttachmentType.NONE }
        attachmentId = ByteBufUtils.readUTF8String(buf).take(MAX_ID_LENGTH)
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(gunSlotIndex)
        buf.writeInt(attachmentType.ordinal)
        ByteBufUtils.writeUTF8String(buf, attachmentId)
    }

    override fun onMessage(message: ClientMessageInstallVirtualAttachment, ctx: MessageContext): IMessage? {
        val player: EntityPlayerMP = ctx.serverHandler.player
        player.serverWorld.addScheduledTask {
            if (!Tweaks.canRefit(player)) {
                return@addScheduledTask
            }
            if (message.gunSlotIndex !in 0 until player.inventory.sizeInventory || message.attachmentType == AttachmentType.NONE) {
                return@addScheduledTask
            }
            val attachmentId = runCatching { ResourceLocation(message.attachmentId) }.getOrNull() ?: return@addScheduledTask
            val gunStack = player.inventory.getStackInSlot(message.gunSlotIndex)
            val iGun = IGun.getIGunOrNull(gunStack) ?: return@addScheduledTask
            if (iGun.hasAttachmentLock(gunStack)) {
                return@addScheduledTask
            }
            if (!VirtualOemAttachment.isAllowedVirtualOem(iGun.getGunId(gunStack), attachmentId, message.attachmentType)) {
                return@addScheduledTask
            }
            val virtualAttachment = VirtualOemAttachment.create(attachmentId)
            val iAttachment = IAttachment.getIAttachmentOrNull(virtualAttachment) ?: return@addScheduledTask
            if (iAttachment.getType(virtualAttachment) != message.attachmentType || !iGun.allowAttachment(gunStack, virtualAttachment)) {
                return@addScheduledTask
            }
            val previous = iGun.getAttachment(gunStack, message.attachmentType)
            val returnsPrevious = !previous.isEmpty && !VirtualOemAttachment.isMarked(previous)
            if (returnsPrevious && player.inventory.firstEmptyStack == -1) {
                return@addScheduledTask
            }
            val beforeRefit = gunStack.copy()
            val swapResult = LegacyGunRefitRuntime.swapAttachment(gunStack, virtualAttachment, message.attachmentType) ?: return@addScheduledTask
            TACZCriteria.onGunRefit(player, beforeRefit, gunStack)
            if (returnsPrevious) {
                ItemHandlerHelper.giveItemToPlayer(player, swapResult.previousAttachment)
            }
            if (swapResult.requiresAmmoRefund) {
                LegacyGunRefitRuntime.refundLoadedAmmo(gunStack, player.capabilities.isCreativeMode).refundStacks.forEach { stack ->
                    ItemHandlerHelper.giveItemToPlayer(player, stack)
                }
            }
            player.inventory.markDirty()
            player.inventoryContainer.detectAndSendChanges()
            TACZNetworkHandler.sendToPlayer(ServerMessageRefreshRefitScreen(), player)
        }
        return null
    }

    private companion object {
        const val MAX_ID_LENGTH: Int = 256
    }
}
