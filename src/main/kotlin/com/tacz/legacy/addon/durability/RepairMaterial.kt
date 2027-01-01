package com.tacz.legacy.addon.durability

import com.tacz.legacy.common.application.gunsmith.ModernMaterials
import com.tacz.legacy.common.crafting.ModernTags
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.registry.ForgeRegistries
import net.minecraftforge.oredict.OreDictionary

/** 修理用的材料。写法见设置 RepairItem：物品名（新旧版本都可以）、`ore:矿物词典名`、`#标签`，用逗号隔开时取第一个存在的 */
internal class RepairMaterial private constructor(val stacks: List<ItemStack>) {
    fun matches(stack: ItemStack): Boolean = !stack.isEmpty && stacks.any { OreDictionary.itemMatches(it, stack, false) }

    companion object {
        fun parse(text: String): RepairMaterial {
            val names = text.split(',').map(String::trim).filter(String::isNotEmpty)
            // 写出来的材料都不存在时才用设置 MaterialSubstitutes 里的替代物品
            return RepairMaterial(
                names.firstNotNullOfOrNull { existing(it).takeIf(List<ItemStack>::isNotEmpty) }
                    ?: names.firstNotNullOfOrNull { substitutes(it).takeIf(List<ItemStack>::isNotEmpty) }
                    ?: emptyList(),
            )
        }

        private fun existing(name: String): List<ItemStack> = when {
            name.startsWith("#") -> ModernTags.existing(name.substring(1))
            name.startsWith("ore:") -> OreDictionary.getOres(name.removePrefix("ore:"), false).map(ItemStack::copy)
            else -> {
                val id = ResourceLocation(name.substringBefore('@').lowercase())
                val meta = name.substringAfter('@', "")
                ModernMaterials.sameItem(id).takeIf { meta.isEmpty() && it.isNotEmpty() }
                    ?: ForgeRegistries.ITEMS.takeIf { it.containsKey(id) }?.getValue(id)
                        ?.let { listOf(ItemStack(it, 1, if (meta == "*") OreDictionary.WILDCARD_VALUE else meta.toIntOrNull() ?: 0)) }
                    ?: emptyList()
            }
        }

        private fun substitutes(name: String): List<ItemStack> = when {
            name.startsWith("#") -> ModernMaterials.forTag(name.substring(1))
            name.startsWith("ore:") -> emptyList()
            else -> ModernMaterials.forMissingItem(ResourceLocation(name.substringBefore('@').lowercase()))
        }
    }
}
