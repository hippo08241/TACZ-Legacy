package com.tacz.legacy.common.block.entity

import com.tacz.legacy.common.block.LegacyStatueBlock
import com.tacz.legacy.common.block.LegacyTallBlock
import net.minecraft.block.Block
import net.minecraft.block.state.IBlockState
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.EnumParticleTypes
import net.minecraft.util.ITickable

internal class StatueTileEntity : DisplayTileEntity(), ITickable {
    internal var gun: ItemStack = ItemStack.EMPTY
        private set

    /** 换上新枪，原来的枪掉在雕像前 */
    internal fun setGun(stack: ItemStack, state: IBlockState) {
        dropGun(state)
        gun = stack.copy().apply { count = 1 }
        sync()
    }

    internal fun dropGun(state: IBlockState) {
        if (gun.isEmpty) {
            return
        }
        Block.spawnAsEntity(world, pos.offset(state.getValue(LegacyTallBlock.FACING)).up(), gun)
        gun = ItemStack.EMPTY
        sync()
    }

    override fun update() {
        if (!world.isRemote || gun.isEmpty || world.totalWorldTime % PARTICLE_INTERVAL != 0L) {
            return
        }
        val state = world.getBlockState(pos)
        if (state.block !is LegacyStatueBlock) {
            return
        }
        val facing = state.getValue(LegacyTallBlock.FACING)
        fun drift() = -0.02 + world.rand.nextDouble() * 0.04
        world.spawnParticle(
            EnumParticleTypes.END_ROD,
            pos.x + facing.xOffset * 0.75 + 0.5, pos.y + 2.25, pos.z + facing.zOffset * 0.75 + 0.5,
            drift(), drift(), drift(),
        )
    }

    override fun readFromNBT(compound: NBTTagCompound) {
        super.readFromNBT(compound)
        gun = ItemStack(compound.getCompoundTag(if (compound.hasKey(OLD_ITEM_TAG)) OLD_ITEM_TAG else ITEM_TAG))
    }

    override fun writeToNBT(compound: NBTTagCompound): NBTTagCompound {
        super.writeToNBT(compound)
        compound.setTag(ITEM_TAG, gun.writeToNBT(NBTTagCompound()))
        return compound
    }

    private companion object {
        const val ITEM_TAG = "Item"

        /** 旧版本存档里的键名 */
        const val OLD_ITEM_TAG = "StoredItem"
        const val PARTICLE_INTERVAL = 100L
    }
}
