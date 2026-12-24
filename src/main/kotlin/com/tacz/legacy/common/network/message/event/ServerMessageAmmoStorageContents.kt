package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.common.inventory.AmmoStorageContainer
import com.tacz.legacy.common.inventory.AmmoStorageEntry
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraft.item.ItemStack
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/** S2C：弹药储存箱界面的内容（上游 ServerMessageAmmoStorageContents）。 */
public class ServerMessageAmmoStorageContents() : IMessage {
    private var windowId: Int = 0
    private var capacityStacks: Int = 0
    private var usedStacks: Long = 0
    private var entries: List<AmmoStorageEntry> = emptyList()

    internal constructor(windowId: Int, capacityStacks: Int, usedStacks: Long, entries: List<AmmoStorageEntry>) : this() {
        this.windowId = windowId
        this.capacityStacks = capacityStacks
        this.usedStacks = usedStacks
        this.entries = entries
    }

    override fun fromBytes(buf: ByteBuf) {
        windowId = buf.readInt()
        capacityStacks = buf.readInt()
        usedStacks = buf.readLong()
        val size = buf.readShort().toInt().coerceIn(0, 64)
        entries = List(size) {
            val id = buf.readInt()
            val sample: ItemStack = ByteBufUtils.readItemStack(buf)
            AmmoStorageEntry(id, sample, buf.readLong(), buf.readLong())
        }
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(windowId)
        buf.writeInt(capacityStacks)
        buf.writeLong(usedStacks)
        buf.writeShort(entries.size)
        entries.forEach { entry ->
            buf.writeInt(entry.id)
            ByteBufUtils.writeItemStack(buf, entry.sample)
            buf.writeLong(entry.count)
            buf.writeLong(entry.remaining)
        }
    }

    public class Handler : IMessageHandler<ServerMessageAmmoStorageContents, IMessage?> {
        override fun onMessage(message: ServerMessageAmmoStorageContents, ctx: MessageContext): IMessage? {
            val mc = Minecraft.getMinecraft()
            mc.addScheduledTask {
                val container = mc.player?.openContainer as? AmmoStorageContainer ?: return@addScheduledTask
                if (container.windowId == message.windowId) {
                    container.setContents(message.capacityStacks, message.usedStacks, message.entries)
                }
            }
            return null
        }
    }
}
