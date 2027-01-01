package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.common.advancement.TACZCriteria
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.item.VirtualOemAttachment
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageRefreshRefitScreen
import io.netty.buffer.ByteBuf
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext
import net.minecraftforge.items.ItemHandlerHelper

public class ClientMessageUnloadAttachment() : IMessage, IMessageHandler<ClientMessageUnloadAttachment, IMessage?> {
    private var gunSlotIndex: Int = -1
    private var attachmentType: AttachmentType = AttachmentType.NONE

    public constructor(gunSlotIndex: Int, attachmentType: AttachmentType) : this() {
        this.gunSlotIndex = gunSlotIndex
        this.attachmentType = attachmentType
    }

    override fun fromBytes(buf: ByteBuf) {
        gunSlotIndex = buf.readInt()
        attachmentType = AttachmentType.values().getOrElse(buf.readInt()) { AttachmentType.NONE }
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(gunSlotIndex)
        buf.writeInt(attachmentType.ordinal)
    }

    override fun onMessage(message: ClientMessageUnloadAttachment, ctx: MessageContext): IMessage? {
        val player: EntityPlayerMP = ctx.serverHandler.player
        player.serverWorld.addScheduledTask {
            if (!Tweaks.canRefit(player)) {
                return@addScheduledTask
            }
            if (message.gunSlotIndex !in 0 until player.inventory.sizeInventory) {
                return@addScheduledTask
            }
            val gunStack = player.inventory.getStackInSlot(message.gunSlotIndex)
            val iGun = IGun.getIGunOrNull(gunStack) ?: return@addScheduledTask
            // 先校验配件锁再发放物品：否则锁定的枪会先把配件给玩家、随后拆卸被拒绝，造成复制
            if (iGun.hasAttachmentLock(gunStack)) {
                return@addScheduledTask
            }
            val currentAttachment = iGun.getAttachment(gunStack, message.attachmentType)
            if (currentAttachment.isEmpty) {
                return@addScheduledTask
            }
            // 原厂（OEM）配件拆下后直接消失，不返还物品
            val returnsItem = !VirtualOemAttachment.isMarked(currentAttachment)
            if (returnsItem && !player.inventory.addItemStackToInventory(currentAttachment.copy())) {
                return@addScheduledTask
            }
            val beforeRefit = gunStack.copy()
            val unloadResult = LegacyGunRefitRuntime.unloadAttachment(gunStack, message.attachmentType) ?: return@addScheduledTask
            TACZCriteria.onGunRefit(player, beforeRefit, gunStack)
            if (unloadResult.requiresAmmoRefund) {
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
}
