package com.tacz.legacy.common.inventory

import net.minecraft.inventory.IInventory
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagList
import net.minecraftforge.common.util.Constants
import net.minecraftforge.items.IItemHandler

/**
 * 弹药储存箱的特殊库存（移植自上游 AmmoStorageInventory）：每格一种弹药，数量用 long 存放，总容量按“组”计算。
 * 不作为普通容器提供，避免被按格意外操作；漏斗、管道等通过 [IItemHandler] 存取。
 */
internal class AmmoStorageInventory(
    types: Int,
    private val capacity: () -> Int,
    private val validator: (ItemStack) -> Boolean,
    private val stackSize: (ItemStack) -> Int,
    private val onChanged: () -> Unit,
) : IItemHandler {
    internal class Entry(internal val sample: ItemStack, internal var count: Long)

    private val entries: Array<Entry?> = arrayOfNulls(types)

    /** 内容每次变化都会递增，容器据此决定是否向客户端同步 */
    internal var revision: Long = 0
        private set

    internal val capacityStacks: Int get() = capacity().coerceAtLeast(0)

    internal val usedStacks: Long get() = entries.fold(0L) { sum, entry -> if (entry == null) sum else saturatedAdd(sum, stacksFor(entry.count, entry.sample)) }

    internal fun contents(): List<Entry> = entries.filterNotNull()

    /** 还能放入多少发，包括已有条目最后一组没装满的部分 */
    internal fun remainingCapacity(sample: ItemStack): Long {
        if (sample.isEmpty || !validator(sample)) {
            return 0
        }
        val slot = findMatching(sample)
        if (slot < 0 && findEmpty() < 0) {
            return 0
        }
        val used = usedStacks
        val capacity = capacityStacks
        if (used > capacity) {
            // 重载枪包可能让容量或堆叠数变小：保留已有弹药，但不能再放入
            return 0
        }
        val count = entries.getOrNull(slot)?.count ?: 0
        return ((capacity - used + stacksFor(count, sample)) * sizeOf(sample) - count).coerceAtLeast(0)
    }

    /** @return 实际放入的数量 */
    internal fun insert(stack: ItemStack, simulate: Boolean): Int {
        if (stack.isEmpty || !validator(stack)) {
            return 0
        }
        val slot = findMatching(stack).takeIf { it >= 0 } ?: findEmpty()
        return if (slot < 0) 0 else insertIntoSlot(slot, stack, simulate)
    }

    private fun insertIntoSlot(slot: Int, stack: ItemStack, simulate: Boolean): Int {
        val entry = entries[slot]
        val matching = findMatching(stack)
        if ((entry != null && !isSame(entry.sample, stack)) || (matching >= 0 && matching != slot)) {
            return 0
        }
        val inserted = minOf(stack.count.toLong(), remainingCapacity(stack)).toInt()
        if (!simulate && inserted > 0) {
            if (entry == null) entries[slot] = Entry(copyWithCount(stack, 1), inserted.toLong()) else entry.count += inserted
            changed()
        }
        return inserted
    }

    /** 批量取出：与 [extractItem] 不同，可以一次返回多于一组 */
    internal fun extract(sample: ItemStack, amount: Int, simulate: Boolean): ItemStack {
        val slot = if (sample.isEmpty) -1 else findMatching(sample)
        return if (slot < 0) ItemStack.EMPTY else extractFromSlot(slot, amount, simulate)
    }

    private fun extractFromSlot(slot: Int, amount: Int, simulate: Boolean): ItemStack {
        val entry = entries[slot] ?: return ItemStack.EMPTY
        val extracted = minOf(amount.coerceAtLeast(0).toLong(), entry.count).toInt()
        if (extracted == 0) {
            return ItemStack.EMPTY
        }
        val result = copyWithCount(entry.sample, extracted)
        if (!simulate) {
            entry.count -= extracted
            if (entry.count == 0L) {
                entries[slot] = null
            }
            changed()
        }
        return result
    }

    /** 只取出放得下的数量：先并入已有的同种弹药，再放进空格，都从最后一格往前找 */
    internal fun moveToInventory(target: IInventory, targetSlots: Int, sample: ItemStack, amount: Int): Int {
        if (sample.isEmpty || amount <= 0) {
            return 0
        }
        var remaining = amount
        val limit = minOf(target.inventoryStackLimit, sample.maxStackSize)
        for (emptySlots in listOf(false, true)) {
            for (slot in minOf(targetSlots, target.sizeInventory) - 1 downTo 0) {
                if (remaining <= 0) {
                    break
                }
                val existing = target.getStackInSlot(slot)
                if (existing.isEmpty != emptySlots || !target.isItemValidForSlot(slot, sample) || (!existing.isEmpty && !isSame(existing, sample))) {
                    continue
                }
                val extracted = extract(sample, minOf(remaining, (limit - existing.count).coerceAtLeast(0)), false)
                if (!extracted.isEmpty) {
                    remaining -= extracted.count
                    target.setInventorySlotContents(slot, copyWithCount(extracted, existing.count + extracted.count))
                }
            }
        }
        val moved = amount - remaining
        if (moved > 0) {
            target.markDirty()
        }
        return moved
    }

    internal fun comparatorSignal(): Int {
        val used = usedStacks
        val capacity = capacityStacks.coerceAtLeast(1)
        return if (used == 0L) 0 else (14L * minOf(used, capacity.toLong()) / capacity + 1).toInt()
    }

    // ---- IItemHandler ----

    override fun getSlots(): Int = entries.size

    override fun getStackInSlot(slot: Int): ItemStack =
        entries.getOrNull(slot)?.let { copyWithCount(it.sample, minOf(it.count, Int.MAX_VALUE.toLong()).toInt()) } ?: ItemStack.EMPTY

    override fun insertItem(slot: Int, stack: ItemStack, simulate: Boolean): ItemStack {
        if (!isItemValid(slot, stack)) {
            return stack
        }
        val inserted = insertIntoSlot(slot, stack, simulate)
        return if (inserted == stack.count) ItemStack.EMPTY else copyWithCount(stack, stack.count - inserted)
    }

    override fun extractItem(slot: Int, amount: Int, simulate: Boolean): ItemStack {
        val entry = entries.getOrNull(slot) ?: return ItemStack.EMPTY
        return extractFromSlot(slot, minOf(amount, entry.sample.maxStackSize), simulate)
    }

    override fun getSlotLimit(slot: Int): Int {
        if (slot !in entries.indices) {
            return 0
        }
        val entry = entries[slot] ?: return Int.MAX_VALUE
        return minOf(Int.MAX_VALUE.toLong(), capacityStacks.toLong() * sizeOf(entry.sample)).toInt()
    }

    override fun isItemValid(slot: Int, stack: ItemStack): Boolean = slot in entries.indices && !stack.isEmpty && validator(stack)

    // ---- 存档 ----

    internal fun save(): NBTTagList {
        val list = NBTTagList()
        entries.forEachIndexed { slot, entry ->
            if (entry != null) {
                list.appendTag(NBTTagCompound().apply {
                    setByte(SLOT_TAG, slot.toByte())
                    setTag(ITEM_TAG, entry.sample.writeToNBT(NBTTagCompound()))
                    setLong(COUNT_TAG, entry.count)
                })
            }
        }
        return list
    }

    /**
     * 读取内容，相同的弹药合并，超出容量的部分也保留。旧存档没有格子编号，按顺序放。
     * 与上游不同，当前枪包里没有的弹药也留着：暂时卸下枪包再打开存档时，弹药不会消失。
     */
    internal fun load(list: NBTTagList) {
        entries.fill(null)
        for (i in 0 until list.tagCount()) {
            val tag = list.getCompoundTagAt(i)
            val sample = ItemStack(tag.getCompoundTag(ITEM_TAG))
            val count = tag.getLong(COUNT_TAG)
            if (sample.isEmpty || count <= 0) {
                continue
            }
            val matching = findMatching(sample)
            if (matching >= 0) {
                entries[matching]?.let { it.count = saturatedAdd(it.count, count) }
                continue
            }
            val saved = if (tag.hasKey(SLOT_TAG, Constants.NBT.TAG_ANY_NUMERIC)) tag.getInteger(SLOT_TAG) else -1
            val slot = if (saved in entries.indices && entries[saved] == null) saved else findEmpty()
            if (slot >= 0) {
                entries[slot] = Entry(copyWithCount(sample, 1), count)
            }
        }
        revision++
    }

    private fun changed() {
        revision++
        onChanged()
    }

    private fun sizeOf(sample: ItemStack): Int = stackSize(sample).coerceAtLeast(1)

    private fun stacksFor(count: Long, sample: ItemStack): Long = if (count == 0L) 0 else 1 + (count - 1) / sizeOf(sample)

    private fun findMatching(sample: ItemStack): Int = entries.indexOfFirst { it != null && isSame(it.sample, sample) }

    private fun findEmpty(): Int = entries.indexOfFirst { it == null }

    internal companion object {
        private const val SLOT_TAG: String = "Slot"
        private const val ITEM_TAG: String = "Item"
        private const val COUNT_TAG: String = "Count"

        internal fun isSame(a: ItemStack, b: ItemStack): Boolean = ItemStack.areItemsEqual(a, b) && ItemStack.areItemStackTagsEqual(a, b)

        private fun copyWithCount(stack: ItemStack, count: Int): ItemStack = stack.copy().also { it.count = count }

        private fun saturatedAdd(left: Long, right: Long): Long = if (left > Long.MAX_VALUE - right) Long.MAX_VALUE else left + right
    }
}
