package com.tacz.legacy.addon.durability

import net.minecraft.enchantment.Enchantment
import net.minecraft.init.Enchantments
import net.minecraft.item.Item
import net.minecraft.item.ItemStack

/**
 * 枪和配件的基类：启用 [GunDurability] 后，把耐久接到原版的耐久条、铁砧合并、经验修补和附魔上。
 * 没有启用时每一项都与普通的 [Item] 相同。
 */
internal abstract class DurableItem : Item() {
    override fun getMaxDamage(stack: ItemStack): Int = GunDurability.profile(stack)?.maxDurability ?: super.getMaxDamage(stack)

    override fun getDamage(stack: ItemStack): Int =
        if (GunDurability.profile(stack) != null) GunDurability.damage(stack) else super.getDamage(stack)

    override fun setDamage(stack: ItemStack, damage: Int) {
        val profile = GunDurability.profile(stack)
        if (profile != null) GunDurability.setDamage(stack, damage, profile) else super.setDamage(stack, damage)
    }

    override fun isDamaged(stack: ItemStack): Boolean = getDamage(stack) > 0

    override fun isEnchantable(stack: ItemStack): Boolean = super.isEnchantable(stack) || GunDurability.profile(stack) != null

    override fun getItemEnchantability(stack: ItemStack): Int =
        if (GunDurability.profile(stack) != null) GunDurability.tableEnchantability else super.getItemEnchantability(stack)

    override fun canApplyAtEnchantingTable(stack: ItemStack, enchantment: Enchantment): Boolean =
        super.canApplyAtEnchantingTable(stack, enchantment) ||
            (enchantment === Enchantments.UNBREAKING || enchantment === Enchantments.MENDING) && GunDurability.profile(stack) != null
}
