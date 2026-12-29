package com.tacz.legacy.common.crafting

import com.google.gson.JsonObject
import com.tacz.legacy.common.application.gunsmith.ModernMaterials
import it.unimi.dsi.fastutil.ints.IntList
import net.minecraft.item.ItemStack
import net.minecraft.item.crafting.Ingredient
import net.minecraft.util.JsonUtils
import net.minecraftforge.common.crafting.IIngredientFactory
import net.minecraftforge.common.crafting.JsonContext
import net.minecraftforge.oredict.OreDictionary
import net.minecraftforge.oredict.OreIngredient

/**
 * 工作台配方里 1.12 没有的材料（`tacz:modern_tag`）：矿物词典 ore 里有东西就用矿物词典，
 * 没有就按 [ModernMaterials] 的规则找回移植模组的物品或替代材料，与枪械工作台的配方一致。
 */
internal class ModernTagIngredientFactory : IIngredientFactory {
    override fun parse(context: JsonContext, json: JsonObject): Ingredient =
        ModernTagIngredient(JsonUtils.getString(json, "ore"), JsonUtils.getString(json, "tag"))
}

/** 其他模组可能在配方加载之后才登记矿物词典，所以每次使用时再判断 */
internal class ModernTagIngredient(ore: String, tag: String) : Ingredient(0) {
    private val ores: List<ItemStack> = OreDictionary.getOres(ore)
    private val fromOres = OreIngredient(ore)
    private val substitute: Ingredient by lazy { ModernMaterials.forTag(tag)?.let { fromStacks(it) } ?: EMPTY }

    private fun current(): Ingredient = if (ores.isEmpty()) substitute else fromOres

    override fun getMatchingStacks(): Array<ItemStack> = current().getMatchingStacks()

    override fun apply(stack: ItemStack?): Boolean = current().apply(stack)

    override fun getValidItemStacksPacked(): IntList = current().validItemStacksPacked
}
