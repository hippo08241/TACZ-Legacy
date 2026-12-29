package com.tacz.legacy.common.inventory

import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.inventory.InventoryBasic
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class AmmoStorageInventoryTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    private var stackSize = 64
    private var changes = 0

    private fun storage(capacity: Int = 10, types: Int = 3) =
        AmmoStorageInventory(types, { capacity }, { it.item !== Items.APPLE }, { stackSize }, { changes++ })

    private fun stack(item: Item, count: Int) = ItemStack(item, count)

    @Test
    fun `capacity counts whole stacks and fills the last partial stack`() {
        val storage = storage(capacity = 2)
        assertEquals(100, storage.insert(stack(Items.IRON_INGOT, 100), false))
        assertEquals(2L, storage.usedStacks)
        assertEquals(28L, storage.remainingCapacity(stack(Items.IRON_INGOT, 1)))
        assertEquals(0L, storage.remainingCapacity(stack(Items.GOLD_INGOT, 1)))
        assertEquals(28, storage.insert(stack(Items.IRON_INGOT, 64), true))
        assertEquals(1, changes)
        assertEquals(0, storage.insert(stack(Items.APPLE, 5), false))
    }

    @Test
    fun `nothing can be added once a reload shrinks the stack size below the stock`() {
        val storage = storage(capacity = 2)
        storage.insert(stack(Items.IRON_INGOT, 100), false)
        stackSize = 30
        assertEquals(4L, storage.usedStacks)
        // 最后一组只装了 10 发，但总量已超出容量
        assertEquals(0L, storage.remainingCapacity(stack(Items.IRON_INGOT, 1)))
        assertEquals(100, storage.extract(stack(Items.IRON_INGOT, 1), 200, false).count)
    }

    @Test
    fun `pipes insert and extract through slots`() {
        val storage = storage()
        assertEquals(3, storage.slots)
        assertTrue(storage.insertItem(1, stack(Items.IRON_INGOT, 64), false).isEmpty)
        assertTrue(storage.insertItem(1, stack(Items.IRON_INGOT, 64), false).isEmpty)
        assertEquals(128, storage.getStackInSlot(1).count)
        // 同一种弹药只占一格，别的格子不再接受
        assertEquals(5, storage.insertItem(0, stack(Items.IRON_INGOT, 5), false).count)
        assertEquals(5, storage.insertItem(0, stack(Items.APPLE, 5), false).count)
        assertFalse(storage.isItemValid(3, stack(Items.IRON_INGOT, 1)))
        assertEquals(640, storage.getSlotLimit(1))
        // 一次最多取出一组
        assertEquals(64, storage.extractItem(1, 1000, true).count)
        assertEquals(64, storage.extractItem(1, 1000, false).count)
        assertEquals(64, storage.extractItem(1, 1000, false).count)
        assertTrue(storage.getStackInSlot(1).isEmpty)
        assertTrue(storage.extractItem(1, 1, false).isEmpty)
    }

    @Test
    fun `quick move merges into matching stacks before using empty slots from the end`() {
        val storage = storage()
        storage.insert(stack(Items.IRON_INGOT, 100), false)
        val player = InventoryBasic("player", false, 5)
        player.setInventorySlotContents(1, stack(Items.IRON_INGOT, 60))
        player.setInventorySlotContents(4, stack(Items.GOLD_INGOT, 1))
        assertEquals(64, storage.moveToInventory(player, 5, stack(Items.IRON_INGOT, 1), 64))
        assertEquals(listOf(0, 64, 0, 60, 1), (0 until 5).map { player.getStackInSlot(it).count })
        assertEquals(36L, storage.contents().single().count)
        // 只取出放得下的数量
        player.setInventorySlotContents(0, stack(Items.GOLD_INGOT, 1))
        player.setInventorySlotContents(2, stack(Items.GOLD_INGOT, 1))
        assertEquals(4, storage.moveToInventory(player, 5, stack(Items.IRON_INGOT, 1), 64))
        assertEquals(32L, storage.contents().single().count)
    }

    @Test
    fun `comparator signal grows with used stacks`() {
        val storage = storage(capacity = 14)
        assertEquals(0, storage.comparatorSignal())
        storage.insert(stack(Items.IRON_INGOT, 1), false)
        assertEquals(2, storage.comparatorSignal())
        storage.insert(stack(Items.IRON_INGOT, 64 * 14), false)
        assertEquals(15, storage.comparatorSignal())
    }

    @Test
    fun `saves keep slots and old saves without slots load in order`() {
        val storage = storage()
        storage.insertItem(2, stack(Items.IRON_INGOT, 5), false)
        val loaded = storage(capacity = 0).also { it.load(storage.save()) }
        assertEquals(5, loaded.getStackInSlot(2).count)
        val old = NBTTagList()
        for ((item, count) in listOf(Items.IRON_INGOT to 7L, Items.GOLD_INGOT to 3_000_000_000L, Items.IRON_INGOT to 1L)) {
            old.appendTag(NBTTagCompound().apply {
                setTag("Item", ItemStack(item).writeToNBT(NBTTagCompound()))
                setLong("Count", count)
            })
        }
        loaded.load(old)
        assertEquals(listOf(8L, 3_000_000_000L), loaded.contents().map { it.count })
        assertEquals(Int.MAX_VALUE, loaded.getStackInSlot(1).count)
    }
}
