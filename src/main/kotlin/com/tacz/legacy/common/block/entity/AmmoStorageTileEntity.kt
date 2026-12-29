package com.tacz.legacy.common.block.entity

import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.common.block.LegacyAmmoStorageBlock
import com.tacz.legacy.common.inventory.AmmoStorageInventory
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.EnumFacing
import net.minecraft.util.ResourceLocation
import net.minecraftforge.common.capabilities.Capability
import net.minecraftforge.common.util.Constants
import net.minecraftforge.items.CapabilityItemHandler

/**
 * 弹药储存箱（移植自上游 AmmoStorageBlockEntity）：最多 [MAX_AMMO_TYPES] 种弹药，库存逻辑见 [AmmoStorageInventory]。
 * 六个面都提供物品处理能力，漏斗和管道可以存取。
 */
internal class AmmoStorageTileEntity : TileEntity() {
    internal val inventory: AmmoStorageInventory =
        AmmoStorageInventory(MAX_AMMO_TYPES, { capacityStacks }, { isValidAmmo(it) }, ItemStack::getMaxStackSize, { changed() })

    internal val capacityStacks: Int
        get() = (world?.getBlockState(pos)?.block as? LegacyAmmoStorageBlock)?.capacityStacks ?: LegacyAmmoStorageBlock.IRON_CAPACITY_STACKS

    internal fun contents(): List<AmmoStorageInventory.Entry> = inventory.contents()

    /** 按弹药 ID 取出（用于给弹药盒补充） */
    internal fun extractAmmo(ammoId: ResourceLocation, amount: Int, simulate: Boolean): ItemStack {
        val entry = contents().firstOrNull { (it.sample.item as? IAmmo)?.getAmmoId(it.sample) == ammoId } ?: return ItemStack.EMPTY
        return inventory.extract(entry.sample, amount, simulate)
    }

    internal fun isUsableByPlayer(player: EntityPlayer): Boolean =
        world?.getTileEntity(pos) === this && player.getDistanceSq(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5) <= 64.0

    private fun changed() {
        markDirty()
        world?.updateComparatorOutputLevel(pos, blockType)
    }

    override fun hasCapability(capability: Capability<*>, facing: EnumFacing?): Boolean =
        capability === CapabilityItemHandler.ITEM_HANDLER_CAPABILITY || super.hasCapability(capability, facing)

    override fun <T : Any?> getCapability(capability: Capability<T>, facing: EnumFacing?): T? =
        if (capability === CapabilityItemHandler.ITEM_HANDLER_CAPABILITY) {
            CapabilityItemHandler.ITEM_HANDLER_CAPABILITY.cast(inventory)
        } else {
            super.getCapability(capability, facing)
        }

    override fun readFromNBT(compound: NBTTagCompound) {
        super.readFromNBT(compound)
        inventory.load(compound.getTagList(CONTENTS_TAG, Constants.NBT.TAG_COMPOUND))
    }

    override fun writeToNBT(compound: NBTTagCompound): NBTTagCompound = super.writeToNBT(compound).also(::writeContents)

    internal fun writeContents(tag: NBTTagCompound) {
        tag.setTag(CONTENTS_TAG, inventory.save())
    }

    internal companion object {
        internal const val MAX_AMMO_TYPES: Int = 27
        private const val CONTENTS_TAG: String = "Contents"

        /** 读取物品里保存的内容（物品提示用），相同的弹药合并 */
        internal fun readEntries(compound: NBTTagCompound): List<AmmoStorageInventory.Entry> {
            val inventory = AmmoStorageInventory(MAX_AMMO_TYPES, { 0 }, { true }, ItemStack::getMaxStackSize, {})
            inventory.load(compound.getTagList(CONTENTS_TAG, Constants.NBT.TAG_COMPOUND))
            return inventory.contents()
        }

        /** 只接受枪包里存在的弹药 */
        internal fun isValidAmmo(stack: ItemStack): Boolean {
            val ammo = stack.item as? IAmmo ?: return false
            return TACZGunPackRuntimeRegistry.getSnapshot().ammos.containsKey(ammo.getAmmoId(stack))
        }
    }
}
