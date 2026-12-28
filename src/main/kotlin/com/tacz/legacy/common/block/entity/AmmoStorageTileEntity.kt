package com.tacz.legacy.common.block.entity

import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.common.block.LegacyAmmoStorageBlock
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagList
import net.minecraft.tileentity.TileEntity
import net.minecraftforge.common.util.Constants

/**
 * 弹药储存箱（移植自上游 AmmoStorageBlockEntity / AmmoStorageInventory）。
 * 最多 [MAX_AMMO_TYPES] 种弹药，每种按数量（long）存放；总容量按“组”计算，每种弹药按自身的最大堆叠数折算组数。
 */
internal class AmmoStorageTileEntity : TileEntity() {
    internal class Entry(internal val sample: ItemStack, internal var count: Long)

    private val entries: MutableList<Entry> = ArrayList()

    /** 内容每次变化都会递增，容器据此决定是否向客户端同步 */
    internal var revision: Long = 0
        private set

    internal val capacityStacks: Int
        get() = (world?.getBlockState(pos)?.block as? LegacyAmmoStorageBlock)?.capacityStacks ?: LegacyAmmoStorageBlock.IRON_CAPACITY_STACKS

    internal fun contents(): List<Entry> = entries

    internal val usedTypes: Int get() = entries.size

    internal val usedStacks: Long get() = entries.sumOf { stacksFor(it.count, it.sample) }

    internal fun remainingCapacity(sample: ItemStack): Long {
        if (!isValidAmmo(sample)) {
            return 0
        }
        val stackSize = stackSize(sample)
        val freeStacks = (capacityStacks - usedStacks).coerceAtLeast(0)
        // 已有条目最后一组没装满的部分也能继续放
        val partial = find(sample)?.let { stacksFor(it.count, sample) * stackSize - it.count } ?: 0
        if (find(sample) == null && entries.size >= MAX_AMMO_TYPES) {
            return 0
        }
        return freeStacks * stackSize + partial
    }

    /** @return 实际放入的数量 */
    internal fun insert(stack: ItemStack, simulate: Boolean): Int {
        if (stack.isEmpty || !isValidAmmo(stack)) {
            return 0
        }
        val amount = minOf(stack.count.toLong(), remainingCapacity(stack)).toInt()
        if (amount <= 0 || simulate) {
            return amount.coerceAtLeast(0)
        }
        val entry = find(stack)
        if (entry != null) {
            entry.count += amount
        } else {
            entries.add(Entry(stack.copy().apply { count = 1 }, amount.toLong()))
        }
        changed()
        return amount
    }

    internal fun extract(sample: ItemStack, amount: Int, simulate: Boolean): ItemStack {
        val entry = find(sample) ?: return ItemStack.EMPTY
        val taken = minOf(amount.toLong(), entry.count).toInt()
        if (taken <= 0) {
            return ItemStack.EMPTY
        }
        if (!simulate) {
            entry.count -= taken
            if (entry.count <= 0) {
                entries.remove(entry)
            }
            changed()
        }
        return entry.sample.copy().apply { count = taken }
    }

    /** 按弹药 ID 取出（用于给弹药盒补充） */
    internal fun extractAmmo(ammoId: net.minecraft.util.ResourceLocation, amount: Int, simulate: Boolean): ItemStack {
        val entry = entries.firstOrNull { (it.sample.item as? IAmmo)?.getAmmoId(it.sample) == ammoId } ?: return ItemStack.EMPTY
        return extract(entry.sample, amount, simulate)
    }

    /** 取出一组放进玩家背包，放不下的部分退回 */
    internal fun moveToInventory(player: EntityPlayer, sample: ItemStack, amount: Int): Int {
        val extracted = extract(sample, amount, false)
        if (extracted.isEmpty) {
            return 0
        }
        val total = extracted.count
        player.inventory.addItemStackToInventory(extracted)
        if (!extracted.isEmpty) {
            insert(extracted, false)
        }
        return total - extracted.count
    }

    internal fun comparatorSignal(): Int {
        val used = usedStacks
        if (used <= 0) {
            return 0
        }
        return (1 + used * 14 / capacityStacks.coerceAtLeast(1)).toInt().coerceIn(1, 15)
    }

    internal fun isUsableByPlayer(player: EntityPlayer): Boolean =
        world?.getTileEntity(pos) === this && player.getDistanceSq(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5) <= 64.0

    private fun find(sample: ItemStack): Entry? = find(entries, sample)

    private fun changed() {
        revision++
        markDirty()
        world?.updateComparatorOutputLevel(pos, blockType)
    }

    override fun readFromNBT(compound: NBTTagCompound) {
        super.readFromNBT(compound)
        readContents(compound)
    }

    internal fun readContents(compound: NBTTagCompound) {
        entries.clear()
        entries.addAll(readEntries(compound))
        revision++
    }

    override fun writeToNBT(compound: NBTTagCompound): NBTTagCompound {
        val tag = super.writeToNBT(compound)
        writeContents(tag)
        return tag
    }

    internal fun writeContents(tag: NBTTagCompound) {
        val list = NBTTagList()
        entries.forEach { entry ->
            list.appendTag(NBTTagCompound().apply {
                setTag(ITEM_TAG, entry.sample.writeToNBT(NBTTagCompound()))
                setLong(COUNT_TAG, entry.count)
            })
        }
        tag.setTag(CONTENTS_TAG, list)
    }

    internal companion object {
        internal const val MAX_AMMO_TYPES: Int = 27
        internal const val CONTENTS_TAG: String = "Contents"
        private const val ITEM_TAG: String = "Item"
        private const val COUNT_TAG: String = "Count"

        private fun find(entries: List<Entry>, sample: ItemStack): Entry? =
            entries.firstOrNull { it.sample.item === sample.item && ItemStack.areItemStackTagsEqual(it.sample, sample) }

        /** 读取内容，相同的弹药合并；保持放入的先后顺序（界面里的排序在 AmmoStorageContainer） */
        internal fun readEntries(compound: NBTTagCompound): List<Entry> {
            val result = ArrayList<Entry>()
            val list = compound.getTagList(CONTENTS_TAG, Constants.NBT.TAG_COMPOUND)
            for (i in 0 until list.tagCount()) {
                val tag = list.getCompoundTagAt(i)
                val sample = ItemStack(tag.getCompoundTag(ITEM_TAG))
                val count = tag.getLong(COUNT_TAG)
                if (!sample.isEmpty && count > 0 && result.size < MAX_AMMO_TYPES) {
                    sample.count = 1
                    val existing = find(result, sample)
                    if (existing != null) existing.count += count else result.add(Entry(sample, count))
                }
            }
            return result
        }

        /** 只接受枪包里存在的弹药 */
        internal fun isValidAmmo(stack: ItemStack): Boolean {
            val ammo = stack.item as? IAmmo ?: return false
            return TACZGunPackRuntimeRegistry.getSnapshot().ammos.containsKey(ammo.getAmmoId(stack))
        }

        internal fun stackSize(sample: ItemStack): Int = sample.maxStackSize.coerceAtLeast(1)

        private fun stacksFor(count: Long, sample: ItemStack): Long {
            val size = stackSize(sample).toLong()
            return (count + size - 1) / size
        }
    }
}
