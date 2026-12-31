package com.tacz.legacy.common.crafting

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.block.LegacyAmmoStorageBlock
import com.tacz.legacy.common.item.LegacyItems
import net.minecraft.inventory.InventoryCrafting
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.item.crafting.IRecipe
import net.minecraft.util.ResourceLocation
import net.minecraftforge.event.RegistryEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.oredict.ShapedOreRecipe

/**
 * 弹药储存箱升级（上游 AmmoStorageUpgradeRecipe）：中间放储存箱，周围 8 个材料，升级后保留已存的弹药。
 * 铁 + 8 金锭 → 金；金 + 8 钻石 → 钻石。
 */
internal class AmmoStorageUpgradeRecipe(from: Item, material: String, to: Item) :
    ShapedOreRecipe(GROUP, ItemStack(to), "MMM", "MSM", "MMM", 'M', material, 'S', ItemStack(from)) {
    override fun getCraftingResult(inv: InventoryCrafting): ItemStack {
        val result = output.copy()
        val source = inv.getStackInSlot(4)
        source.tagCompound?.getCompoundTag(LegacyAmmoStorageBlock.BLOCK_ENTITY_TAG)?.takeIf { !it.isEmpty }?.let {
            result.setTagInfo(LegacyAmmoStorageBlock.BLOCK_ENTITY_TAG, it.copy())
        }
        return result
    }

    internal companion object {
        private val GROUP = ResourceLocation(TACZLegacy.MOD_ID, "ammo_storage_upgrade")
    }
}

/** 代码注册的特殊配方（储存箱升级、洞洞板染色、枪包自带的工作台配方） */
internal object AmmoStorageRecipeRegisterer {
    @SubscribeEvent
    fun onRegisterRecipes(event: RegistryEvent.Register<IRecipe>) {
        event.registry.register(
            AmmoStorageUpgradeRecipe(LegacyItems.AMMO_STORAGE, "ingotGold", LegacyItems.AMMO_STORAGE_GOLD)
                .setRegistryName(ResourceLocation(TACZLegacy.MOD_ID, "ammo_storage_gold")),
        )
        event.registry.register(
            AmmoStorageUpgradeRecipe(LegacyItems.AMMO_STORAGE_GOLD, "gemDiamond", LegacyItems.AMMO_STORAGE_DIAMOND)
                .setRegistryName(ResourceLocation(TACZLegacy.MOD_ID, "ammo_storage_diamond")),
        )
        event.registry.register(DyeableItemRecipe())
        event.registry.register(PackCraftingDispatcher().setRegistryName(ResourceLocation(TACZLegacy.MOD_ID, "gun_pack_crafting")))
    }
}
