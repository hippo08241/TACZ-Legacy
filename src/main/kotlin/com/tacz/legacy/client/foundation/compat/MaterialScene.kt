package com.tacz.legacy.client.foundation.compat

import com.google.gson.JsonObject
import com.tacz.legacy.client.foundation.compat.CompatSuite.Action
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
import net.minecraft.client.Minecraft
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.item.ItemStack
import net.minecraft.item.crafting.CraftingManager
import net.minecraft.item.crafting.Ingredient
import net.minecraft.util.NonNullList
import net.minecraft.util.ResourceLocation
import net.minecraftforge.common.crafting.JsonContext
import net.minecraftforge.fml.common.registry.ForgeRegistries
import net.minecraftforge.oredict.OreDictionary

/** 记录 1.12 没有的材料最终用的是哪个物品，并用它在服务端真正制作一次 */
internal object MaterialScene {
    /** 配方里的写法 → 物品名里会出现的词 */
    private val MATERIALS: List<Triple<String, String, String>> = listOf(
        Triple("tag", "forge:ingots/copper", "copperingot"),
        Triple("tag", "forge:gems/amethyst", "amethystshard"),
        Triple("tag", "forge:ingots/netherite", "netheriteingot"),
        Triple("item", "minecraft:crying_obsidian", "cryingobsidian"),
        Triple("item", "minecraft:shroomlight", "shroomlight"),
        Triple("item", "minecraft:copper_block", "copperblock"),
    )

    fun actions(): List<Action> = listOf(Action(1500) { CompatSuite.server(::check) })

    private fun check(player: EntityPlayerMP) {
        MATERIALS.forEach { (kind, id, word) ->
            val ingredient = LegacyGunSmithingRuntime.parseIngredient(JsonObject().apply { addProperty(kind, id) }, JsonContext("tacz"))
            val stacks = ingredient.getMatchingStacks()
            CompatSuite.log("MATERIAL $id -> ${stacks.joinToString { describe(it) }.ifEmpty { "NOTHING" }}")
            candidates(word).forEach { stack ->
                CompatSuite.log("  CANDIDATE $id ${describe(stack)} ${if (ingredient.apply(stack)) "ACCEPTED" else "REJECTED"} ores=${OreDictionary.getOreIDs(stack).map(OreDictionary::getOreName)}")
            }
            stacks.firstOrNull()?.let { CompatSuite.log("  CRAFT $id with ${describe(it)}: ${craftWith(player, it)}") }
        }
        val workbench = CraftingManager.getRecipe(ResourceLocation("tacz:ammo_workbench"))
        CompatSuite.log("WORKBENCH ammo_workbench copper=${workbench?.ingredients?.firstOrNull()?.getMatchingStacks()?.joinToString { describe(it) }}")
    }

    /** 其他模组里名字相符的物品，包括带元数据的 */
    private fun candidates(word: String): List<ItemStack> = ForgeRegistries.ITEMS.filterNotNull().flatMap { item ->
        val variants = NonNullList.create<ItemStack>().also { list -> runCatching { item.creativeTabs.filterNotNull().firstOrNull()?.let { item.getSubItems(it, list) } } }
        variants.ifEmpty { listOf(ItemStack(item)) }.filter { stack ->
            val names = listOf(item.registryName!!.path, stack.translationKey, runCatching { stack.displayName }.getOrDefault("")).map { it.lowercase().filter(Char::isLetter) }
            val reversed = word.replace("ingot", "").replace("block", "").let { base -> if (word.contains("ingot")) "ingot$base" else if (word.contains("block")) "block$base" else word }
            names.any { it.endsWith(word) || it.endsWith(reversed) || it.endsWith("${word}name") }
        }
    }

    private fun describe(stack: ItemStack): String = "${stack.item.registryName}@${stack.metadata}"

    private fun craftWith(player: EntityPlayerMP, material: ItemStack): String {
        val recipe = LegacyGunSmithingRuntime.recipes().values.filter { recipe -> recipe.materials.any { matches(it.ingredient, material) } }.minByOrNull { it.materials.size }
            ?: return "NO_RECIPE"
        val creative = player.capabilities.isCreativeMode
        player.capabilities.isCreativeMode = false
        player.inventory.clear()
        recipe.materials.forEach { needed ->
            val stack = if (matches(needed.ingredient, material)) material else needed.ingredient.getMatchingStacks().first()
            var left = needed.count
            while (left > 0) {
                val part = stack.copy().apply { count = minOf(left, maxStackSize); if (metadata == OreDictionary.WILDCARD_VALUE) itemDamage = 0 }
                left -= part.count
                player.inventory.addItemStackToInventory(part)
            }
        }
        val block = recipe.let { found -> WORKBENCHES.firstOrNull { LegacyGunSmithingRuntime.isVisibleForWorkbench(found, it) } }
        val result = block?.let { LegacyGunSmithingRuntime.craft(player, it, recipe.id) }
        val leftover = player.inventory.mainInventory.count { matches(Ingredient.fromStacks(material), it) }
        player.inventory.clear()
        player.capabilities.isCreativeMode = creative
        return "${if (result != null && leftover == 0) "OK" else "FAIL"} recipe=${recipe.id} block=$block result=${result?.item?.registryName}"
    }

    private fun matches(ingredient: Ingredient, stack: ItemStack): Boolean = !stack.isEmpty && ingredient.apply(stack)

    private val WORKBENCHES: List<ResourceLocation> = listOf("gun_smith_table", "attachment_workbench", "ammo_workbench").map { ResourceLocation("tacz", it) }
}
