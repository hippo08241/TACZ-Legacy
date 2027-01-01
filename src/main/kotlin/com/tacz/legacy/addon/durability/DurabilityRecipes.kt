package com.tacz.legacy.addon.durability

import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.item.ItemStack
import net.minecraftforge.oredict.OreDictionary

/** 给配方查看模组用的铁砧修理配方 */
internal object DurabilityRecipes {
    class Recipe(val broken: ItemStack, val materials: List<ItemStack>, val repaired: ItemStack)

    fun all(): List<Recipe> {
        if (!GunDurability.enabled) {
            return emptyList()
        }
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val guns = snapshot.guns.keys.map { id -> ItemStack(LegacyItems.MODERN_KINETIC_GUN).also { LegacyItems.MODERN_KINETIC_GUN.setGunId(it, id) } }
        val attachments = snapshot.attachments.keys.map { id -> ItemStack(LegacyItems.ATTACHMENT).also { LegacyItems.ATTACHMENT.setAttachmentId(it, id) } }
        return (guns + attachments).mapNotNull(::recipe)
    }

    private fun recipe(repaired: ItemStack): Recipe? {
        val profile = GunDurability.profile(repaired) ?: return null
        val count = DurabilityEvents.repair(profile.maxDurability, Int.MAX_VALUE, profile).used
        val materials = profile.repairMaterial.stacks.map { stack ->
            ItemStack(stack.item, minOf(count, stack.maxStackSize), if (stack.metadata == OreDictionary.WILDCARD_VALUE) 0 else stack.metadata)
        }
        if (materials.isEmpty()) {
            return null
        }
        return Recipe(repaired.copy().also { GunDurability.setDamage(it, profile.maxDurability, profile) }, materials, repaired)
    }
}
