package com.tacz.legacy.common.block.entity

import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import net.minecraft.block.state.IBlockState
import net.minecraft.inventory.InventoryHelper
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagList
import net.minecraft.network.NetworkManager
import net.minecraft.network.play.server.SPacketUpdateTileEntity
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.BlockPos
import net.minecraft.world.World
import net.minecraftforge.common.util.Constants

/** 枪械展示柜的 16 个展示格（移植自上游 GunDisplayCaseBlockEntity）。 */
internal class GunDisplayCaseTileEntity : TileEntity() {
    private val items: Array<ItemStack> = Array(LegacyGunDisplayCaseBlock.SLOT_COUNT) { ItemStack.EMPTY }
    private val rotations: ByteArray = ByteArray(LegacyGunDisplayCaseBlock.SLOT_COUNT)

    internal fun getItem(slot: Int): ItemStack = if (isValidSlot(slot)) items[slot] else ItemStack.EMPTY

    /** 0~7，每级 45 度 */
    internal fun getRotation(slot: Int): Int = if (isValidSlot(slot)) rotations[slot].toInt() and 7 else 0

    internal fun facing(): EnumFacing {
        val state = world?.getBlockState(pos)
        return if (state != null && state.block is LegacyGunDisplayCaseBlock) state.getValue(LegacyGunDisplayCaseBlock.FACING) else EnumFacing.NORTH
    }

    internal fun setItem(slot: Int, stack: ItemStack): Boolean {
        if (!isValidSlot(slot) || !items[slot].isEmpty || stack.isEmpty) {
            return false
        }
        items[slot] = stack.copy().apply { count = 1 }
        rotations[slot] = 0
        update()
        return true
    }

    internal fun rotateItem(slot: Int): Boolean {
        if (!isValidSlot(slot) || items[slot].isEmpty) {
            return false
        }
        rotations[slot] = ((rotations[slot] + 1) and 7).toByte()
        update()
        return true
    }

    internal fun dropItem(slot: Int): Boolean {
        val world = world ?: return false
        if (!isValidSlot(slot) || items[slot].isEmpty) {
            return false
        }
        spawn(world, items[slot])
        items[slot] = ItemStack.EMPTY
        rotations[slot] = 0
        update()
        return true
    }

    internal fun removeItem(slot: Int): Boolean {
        if (!isValidSlot(slot) || items[slot].isEmpty) {
            return false
        }
        items[slot] = ItemStack.EMPTY
        rotations[slot] = 0
        update()
        return true
    }

    internal fun dropAllItems() {
        val world = world ?: return
        for (slot in items.indices) {
            if (!items[slot].isEmpty) {
                spawn(world, items[slot])
                items[slot] = ItemStack.EMPTY
                rotations[slot] = 0
            }
        }
        markDirty()
    }

    /** 掉落在展示柜正面一格 */
    private fun spawn(world: World, stack: ItemStack) {
        val front: BlockPos = pos.offset(facing())
        InventoryHelper.spawnItemStack(world, front.x + 0.5, front.y + 0.5, front.z + 0.5, stack.copy())
    }

    private fun update() {
        markDirty()
        val world = world ?: return
        val state: IBlockState = world.getBlockState(pos)
        world.notifyBlockUpdate(pos, state, state, 3)
    }

    private fun isValidSlot(slot: Int): Boolean = slot in 0 until LegacyGunDisplayCaseBlock.SLOT_COUNT

    override fun readFromNBT(compound: NBTTagCompound) {
        super.readFromNBT(compound)
        items.fill(ItemStack.EMPTY)
        rotations.fill(0)
        val list = compound.getTagList(ITEMS_TAG, Constants.NBT.TAG_COMPOUND)
        for (i in 0 until list.tagCount()) {
            val entry = list.getCompoundTagAt(i)
            val slot = entry.getByte(SLOT_TAG).toInt() and 255
            if (isValidSlot(slot) && entry.hasKey(ITEM_TAG, Constants.NBT.TAG_COMPOUND)) {
                items[slot] = ItemStack(entry.getCompoundTag(ITEM_TAG))
            }
        }
        if (compound.hasKey(ROTATIONS_TAG, Constants.NBT.TAG_BYTE_ARRAY)) {
            val saved = compound.getByteArray(ROTATIONS_TAG)
            System.arraycopy(saved, 0, rotations, 0, minOf(saved.size, rotations.size))
        }
    }

    override fun writeToNBT(compound: NBTTagCompound): NBTTagCompound {
        val tag = super.writeToNBT(compound)
        val list = NBTTagList()
        items.forEachIndexed { slot, stack ->
            if (!stack.isEmpty) {
                list.appendTag(NBTTagCompound().apply {
                    setByte(SLOT_TAG, slot.toByte())
                    setTag(ITEM_TAG, stack.writeToNBT(NBTTagCompound()))
                })
            }
        }
        tag.setTag(ITEMS_TAG, list)
        tag.setByteArray(ROTATIONS_TAG, rotations.copyOf())
        return tag
    }

    // 只有朝向/锁定（元数据）变化时保留 TileEntity；换成别的方块才重建
    override fun shouldRefresh(world: World, pos: BlockPos, oldState: IBlockState, newSate: IBlockState): Boolean =
        oldState.block !== newSate.block

    override fun getUpdateTag(): NBTTagCompound = writeToNBT(NBTTagCompound())

    override fun getUpdatePacket(): SPacketUpdateTileEntity = SPacketUpdateTileEntity(pos, 0, updateTag)

    override fun onDataPacket(net: NetworkManager, pkt: SPacketUpdateTileEntity) {
        readFromNBT(pkt.nbtCompound)
    }

    override fun getRenderBoundingBox(): AxisAlignedBB = AxisAlignedBB(pos.add(-2, -2, -2), pos.add(3, 3, 3))

    private companion object {
        const val ITEMS_TAG: String = "Items"
        const val SLOT_TAG: String = "Slot"
        const val ITEM_TAG: String = "Item"
        const val ROTATIONS_TAG: String = "Rotations"
    }
}
