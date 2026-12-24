package com.tacz.legacy.common.item

import com.tacz.legacy.common.block.LegacyAmmoStorageBlock
import com.tacz.legacy.common.block.entity.AmmoStorageTileEntity
import net.minecraft.client.resources.I18n
import net.minecraft.client.util.ITooltipFlag
import net.minecraft.item.ItemBlock
import net.minecraft.item.ItemStack
import net.minecraft.util.text.TextFormatting
import net.minecraft.world.World
import net.minecraftforge.common.util.Constants
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/** 弹药储存箱物品：一次一个（带内容的储存箱不应叠在一起），提示里显示容量与已存弹药。 */
internal class AmmoStorageItem(block: LegacyAmmoStorageBlock) : ItemBlock(block) {
    init {
        maxStackSize = 1
    }

    @SideOnly(Side.CLIENT)
    override fun addInformation(stack: ItemStack, worldIn: World?, tooltip: MutableList<String>, flagIn: ITooltipFlag) {
        tooltip.add(TextFormatting.GRAY.toString() + I18n.format("tooltip.tacz.ammo_storage.description"))
        tooltip.add(TextFormatting.GRAY.toString() + I18n.format("tooltip.tacz.ammo_storage.description.extra"))
        val capacity = (block as LegacyAmmoStorageBlock).capacityStacks
        val list = stack.tagCompound?.getCompoundTag(LegacyAmmoStorageBlock.BLOCK_ENTITY_TAG)
            ?.getTagList(AmmoStorageTileEntity.CONTENTS_TAG, Constants.NBT.TAG_COMPOUND)
        val types = list?.tagCount() ?: 0
        var usedStacks = 0L
        if (list != null) {
            for (i in 0 until list.tagCount()) {
                val entry = list.getCompoundTagAt(i)
                val size = ItemStack(entry.getCompoundTag("Item")).maxStackSize.coerceAtLeast(1).toLong()
                usedStacks += (entry.getLong("Count") + size - 1) / size
            }
        }
        tooltip.add(TextFormatting.GOLD.toString() + I18n.format("gui.tacz.ammo_storage.capacity_detail", usedStacks, capacity))
        tooltip.add(TextFormatting.GOLD.toString() + I18n.format("gui.tacz.ammo_storage.types", types, AmmoStorageTileEntity.MAX_AMMO_TYPES))
        if (list != null) {
            for (i in 0 until minOf(list.tagCount(), 8)) {
                val entry = list.getCompoundTagAt(i)
                val sample = ItemStack(entry.getCompoundTag("Item"))
                tooltip.add(" - ${sample.displayName} x${entry.getLong("Count")}")
            }
            if (list.tagCount() > 8) {
                tooltip.add(" ...")
            }
        }
    }
}
