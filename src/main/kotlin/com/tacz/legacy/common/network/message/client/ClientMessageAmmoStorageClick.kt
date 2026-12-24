package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.common.inventory.AmmoStorageContainer
import io.netty.buffer.ByteBuf
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/** C2S：点击弹药储存箱界面里的虚拟条目（上游 ClientMessageAmmoStorageClick）。entryId 为 -1 表示空格子（只用于放入光标上的弹药）。 */
public class ClientMessageAmmoStorageClick() : IMessage, IMessageHandler<ClientMessageAmmoStorageClick, IMessage?> {
    private var windowId: Int = 0
    private var entryId: Int = -1
    private var action: Int = 0

    public constructor(windowId: Int, entryId: Int, action: Int) : this() {
        this.windowId = windowId
        this.entryId = entryId
        this.action = action
    }

    override fun fromBytes(buf: ByteBuf) {
        windowId = buf.readInt()
        entryId = buf.readInt()
        action = buf.readByte().toInt()
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(windowId)
        buf.writeInt(entryId)
        buf.writeByte(action)
    }

    override fun onMessage(message: ClientMessageAmmoStorageClick, ctx: MessageContext): IMessage? {
        val player = ctx.serverHandler.player
        player.serverWorld.addScheduledTask {
            val container = player.openContainer as? AmmoStorageContainer ?: return@addScheduledTask
            if (container.windowId == message.windowId) {
                container.handleInteraction(message.entryId, message.action)
            }
        }
        return null
    }
}
