package com.tacz.legacy.common.item

import com.tacz.legacy.common.block.LegacyAmmoStorageBlock
import com.tacz.legacy.common.block.entity.AmmoStorageTileEntity
import net.minecraft.client.resources.I18n
import net.minecraft.client.util.ITooltipFlag
import net.minecraft.item.EnumRarity
import net.minecraft.item.ItemBlock
import net.minecraft.item.ItemStack
import net.minecraft.util.text.TextFormatting
import net.minecraft.world.World
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * 弹药储存箱物品：一次一个（带内容的储存箱不应叠在一起），提示里显示已存弹药（上游 AmmoStorageBlockItem）。
 * 金、钻石储存箱的名字与上游一样是黄色和青色，1.12 用稀有度表示。
 */
internal class AmmoStorageItem(private val storageBlock: LegacyAmmoStorageBlock) : ItemBlock(storageBlock) {
    init {
        maxStackSize = 1
    }

    @Deprecated("vanilla")
    override fun getRarity(stack: ItemStack): EnumRarity = when (storageBlock.capacityStacks) {
        LegacyAmmoStorageBlock.GOLD_CAPACITY_STACKS -> EnumRarity.UNCOMMON
        LegacyAmmoStorageBlock.DIAMOND_CAPACITY_STACKS -> EnumRarity.RARE
        else -> EnumRarity.COMMON
    }

    override fun getHighlightTip(item: ItemStack, displayName: String): String = getForgeRarity(item).color.toString() + displayName

    private fun contents(stack: ItemStack): List<Pair<ItemStack, Long>> =
        stack.tagCompound?.getCompoundTag(LegacyAmmoStorageBlock.BLOCK_ENTITY_TAG)?.let(AmmoStorageTileEntity::readEntries)
            ?.map { it.sample to it.count }
            .orEmpty()

    /** 提示里带图标显示的弹药（最多 [MAX_TOOLTIP_ITEMS] 种） */
    internal fun tooltipContents(stack: ItemStack): List<Pair<ItemStack, Long>> = contents(stack).take(MAX_TOOLTIP_ITEMS)

    @SideOnly(Side.CLIENT)
    override fun addInformation(stack: ItemStack, worldIn: World?, tooltip: MutableList<String>, flagIn: ITooltipFlag) {
        val contents = contents(stack)
        val shown = contents.take(MAX_TOOLTIP_ITEMS)
        LegacyRuntimeTooltipSupport.appendAmmoStorageContents(shown, contents.size - shown.size, tooltip)
        tooltip.add(TextFormatting.GRAY.toString() + I18n.format("tooltip.tacz.ammo_storage.description"))
        tooltip.add(TextFormatting.GRAY.toString() + I18n.format("tooltip.tacz.ammo_storage.description.extra"))
    }

    private companion object {
        const val MAX_TOOLTIP_ITEMS: Int = 5
    }
}
