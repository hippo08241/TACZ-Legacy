package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.common.advancement.TACZCriteria
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.item.AttachmentVariants
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageRefreshRefitScreen
import io.netty.buffer.ByteBuf
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/** C2S：在改装界面选用（或恢复默认，ID 为空）配件的外观变体（上游 1.2.0 同名消息）。 */
public class ClientMessageSetAttachmentVariant() : IMessage, IMessageHandler<ClientMessageSetAttachmentVariant, IMessage?> {
    private var gunSlotIndex: Int = -1
    private var attachmentType: AttachmentType = AttachmentType.NONE
    private var variantId: ResourceLocation? = null

    public constructor(gunSlotIndex: Int, attachmentType: AttachmentType, variantId: ResourceLocation?) : this() {
        this.gunSlotIndex = gunSlotIndex
        this.attachmentType = attachmentType
        this.variantId = variantId
    }

    override fun fromBytes(buf: ByteBuf) {
        gunSlotIndex = buf.readInt()
        attachmentType = AttachmentType.values().getOrElse(buf.readInt()) { AttachmentType.NONE }
        variantId = if (buf.readBoolean()) runCatching { ResourceLocation(ByteBufUtils.readUTF8String(buf)) }.getOrNull() else null
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(gunSlotIndex)
        buf.writeInt(attachmentType.ordinal)
        buf.writeBoolean(variantId != null)
        variantId?.let { ByteBufUtils.writeUTF8String(buf, it.toString()) }
    }

    override fun onMessage(message: ClientMessageSetAttachmentVariant, ctx: MessageContext): IMessage? {
        val player: EntityPlayerMP = ctx.serverHandler.player
        player.serverWorld.addScheduledTask {
            if (message.gunSlotIndex !in 0 until player.inventory.sizeInventory || message.attachmentType == AttachmentType.NONE) {
                return@addScheduledTask
            }
            val gunStack = player.inventory.getStackInSlot(message.gunSlotIndex)
            val iGun = IGun.getIGunOrNull(gunStack) ?: return@addScheduledTask
            if (iGun.hasAttachmentLock(gunStack)) {
                return@addScheduledTask
            }
            val attachment = iGun.getAttachment(gunStack, message.attachmentType)
            if (attachment.isEmpty || !AttachmentVariants.select(attachment, message.variantId)) {
                return@addScheduledTask
            }
            val beforeRefit = gunStack.copy()
            iGun.installAttachment(gunStack, attachment)
            TACZCriteria.onGunRefit(player, beforeRefit, gunStack)
            player.inventory.markDirty()
            player.inventoryContainer.detectAndSendChanges()
            TACZNetworkHandler.sendToPlayer(ServerMessageRefreshRefitScreen(), player)
        }
        return null
    }
}
