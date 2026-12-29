package com.tacz.legacy.common.inventory

import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.common.block.entity.AmmoStorageTileEntity
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageAmmoStorageContents
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.inventory.Container
import net.minecraft.inventory.Slot
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation

/** 储存界面里的一格虚拟条目（ID 不复用，避免延迟的点击作用到新弹药上） */
internal class AmmoStorageEntry(val id: Int, val sample: ItemStack, val count: Long, val remaining: Long)

/**
 * 弹药储存箱容器（上游 AmmoStorageMenu）：只有玩家背包是真实槽位，储存内容以虚拟条目显示并通过专用消息同步/点击。
 * [storage] 为 null 时是客户端容器，内容由 [setContents] 写入。
 */
internal class AmmoStorageContainer(
    private val player: EntityPlayer,
    private val storage: AmmoStorageTileEntity?,
) : Container() {
    internal var entries: List<AmmoStorageEntry> = emptyList()
        private set
    internal var capacityStacks: Int = 0
        private set
    internal var usedStacks: Long = 0
        private set
    private var sentRevision: Long = -1
    private var nextEntryId: Int = 0

    init {
        val inventory = player.inventory
        for (row in 0 until 3) {
            for (col in 0 until 9) {
                addSlotToContainer(Slot(inventory, col + row * 9 + 9, INVENTORY_X + col * 18, INVENTORY_Y + row * 18))
            }
        }
        for (col in 0 until 9) {
            addSlotToContainer(Slot(inventory, col, INVENTORY_X + col * 18, HOTBAR_Y))
        }
    }

    internal fun setContents(capacity: Int, used: Long, newEntries: List<AmmoStorageEntry>) {
        capacityStacks = capacity
        usedStacks = used
        entries = newEntries
    }

    override fun detectAndSendChanges() {
        super.detectAndSendChanges()
        val storage = storage ?: return
        val inventory = storage.inventory
        // 重载枪包可能只改变堆叠数：数量没变，但剩余容量变了也要重新同步
        if (inventory.revision == sentRevision && inventory.capacityStacks == capacityStacks && inventory.usedStacks == usedStacks &&
            entries.all { it.remaining == inventory.remainingCapacity(it.sample) }
        ) {
            return
        }
        entries = storage.contents().map { content ->
            val previous = entries.firstOrNull { AmmoStorageInventory.isSame(it.sample, content.sample) }
            AmmoStorageEntry(previous?.id ?: nextEntryId++, content.sample, content.count, inventory.remainingCapacity(content.sample))
        }.sortedWith(ENTRY_ORDER)
        capacityStacks = inventory.capacityStacks
        usedStacks = inventory.usedStacks
        sentRevision = inventory.revision
        (player as? EntityPlayerMP)?.let {
            TACZNetworkHandler.sendToPlayer(ServerMessageAmmoStorageContents(windowId, capacityStacks, usedStacks, entries), it)
        }
    }

    /** 服务端处理虚拟条目的点击 */
    internal fun handleInteraction(entryId: Int, action: Int) {
        val storage = storage?.inventory ?: return
        if (player.isSpectator || !player.isEntityAlive || !canInteractWith(player)) {
            return
        }
        val entry = entries.firstOrNull { it.id == entryId }
        val carried = player.inventory.itemStack
        when {
            action == ACTION_QUICK_MOVE -> entry?.let { storage.moveToInventory(player.inventory, PLAYER_SLOTS, it.sample, it.sample.maxStackSize) }
            !carried.isEmpty -> {
                val requested = if (action == ACTION_PICKUP_HALF) 1 else carried.count
                val inserted = storage.insert(carried.copy().apply { count = requested }, false)
                if (inserted > 0) {
                    carried.shrink(inserted)
                    player.inventory.itemStack = if (carried.isEmpty) ItemStack.EMPTY else carried
                }
            }
            entry != null -> {
                var amount = storage.extract(entry.sample, entry.sample.maxStackSize, true).count
                if (action == ACTION_PICKUP_HALF) {
                    amount = amount / 2 + amount % 2
                }
                player.inventory.itemStack = storage.extract(entry.sample, amount, false)
            }
        }
        (player as? EntityPlayerMP)?.updateHeldItem()
        detectAndSendChanges()
    }

    override fun transferStackInSlot(playerIn: EntityPlayer, index: Int): ItemStack {
        val storage = storage ?: return ItemStack.EMPTY
        val slot = inventorySlots.getOrNull(index) ?: return ItemStack.EMPTY
        val stack = slot.stack
        if (stack.isEmpty) {
            return ItemStack.EMPTY
        }
        if (AmmoStorageTileEntity.isValidAmmo(stack)) {
            val inserted = storage.inventory.insert(stack, false)
            if (inserted == 0) {
                return ItemStack.EMPTY
            }
            stack.shrink(inserted)
        } else if (!mergeItemStack(stack, if (index < 27) 27 else 0, if (index < 27) 36 else 27, false)) {
            return ItemStack.EMPTY
        }
        slot.putStack(if (stack.isEmpty) ItemStack.EMPTY else stack)
        slot.onSlotChanged()
        // 客户端不预测 Shift 点击；而点击处理期间原版不会发送格子的变化，不主动同步的话客户端会留下已经移走的物品
        (playerIn as? EntityPlayerMP)?.sendContainerToPlayer(this)
        // 返回空：避免 GuiContainer 的 Shift 点击循环把同一格反复塞入
        return ItemStack.EMPTY
    }

    override fun canInteractWith(playerIn: EntityPlayer): Boolean = storage == null || storage.isUsableByPlayer(playerIn)

    internal companion object {
        /** 上游 AmmoStorageMenu：弹药索引的 sort → 弹药 ID → NBT */
        val ENTRY_ORDER: Comparator<AmmoStorageEntry> = compareBy<AmmoStorageEntry> { entry ->
            ammoId(entry)?.let { TACZGunPackRuntimeRegistry.getSnapshot().ammos[it]?.sort } ?: Int.MAX_VALUE
        }.thenBy { ammoId(it).toString() }.thenBy { it.sample.tagCompound.toString() }

        private fun ammoId(entry: AmmoStorageEntry): ResourceLocation? = (entry.sample.item as? IAmmo)?.getAmmoId(entry.sample)

        private const val PLAYER_SLOTS: Int = 36
        const val STORAGE_ROWS: Int = 3
        const val STORAGE_COLUMNS: Int = 9
        const val STATUS_HEIGHT: Int = 26
        const val STORAGE_Y: Int = 18 + STATUS_HEIGHT
        const val INVENTORY_X: Int = 8
        const val INVENTORY_Y: Int = 85 + STATUS_HEIGHT
        const val HOTBAR_Y: Int = 143 + STATUS_HEIGHT
        const val ACTION_PICKUP: Int = 0
        const val ACTION_PICKUP_HALF: Int = 1
        const val ACTION_QUICK_MOVE: Int = 2
    }
}
