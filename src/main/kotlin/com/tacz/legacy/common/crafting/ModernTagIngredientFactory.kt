package com.tacz.legacy.common.crafting

import com.google.gson.JsonObject
import com.tacz.legacy.common.application.gunsmith.ModernMaterials
import com.tacz.legacy.common.config.MaterialSubstituteConfigRead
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
 * 没有就按 [ModernMaterials] 的规则找回移植模组的物品或替代物品，与枪械工作台的配方一致。
 */
internal class ModernTagIngredientFactory : IIngredientFactory {
    override fun parse(context: JsonContext, json: JsonObject): Ingredient =
        ModernTagIngredient(JsonUtils.getString(json, "ore"), JsonUtils.getString(json, "tag"))
}

/** 其他模组可能在配方加载之后才登记矿物词典，所以每次使用时再判断 */
internal class ModernTagIngredient(ore: String, private val tag: String) : Ingredient(0) {
    private val ores: List<ItemStack> = OreDictionary.getOres(ore)
    private val fromOres = OreIngredient(ore)
    private var substitute: Ingredient = EMPTY

    @Volatile
    private var substituteRevision: Int = -1

    /** 游戏里没有这种材料时的名字，有的话为 null */
    val missingMaterial: String? get() = if (current().getMatchingStacks().isEmpty()) ModernMaterials.tagMaterial(tag) else null

    private fun current(): Ingredient {
        if (ores.isNotEmpty()) {
            return fromOres
        }
        // 设置改变后要重新查找
        val revision = MaterialSubstituteConfigRead.revision
        if (substituteRevision != revision) {
            substitute = ModernMaterials.forTag(tag).let { if (it.isEmpty()) EMPTY else fromStacks(*it.toTypedArray()) }
            substituteRevision = revision
        }
        return substitute
    }

    override fun getMatchingStacks(): Array<ItemStack> = current().getMatchingStacks()

    /** 没有材料时不能当作空格子，否则少放材料也能合成 */
    override fun apply(stack: ItemStack?): Boolean = current().let { it !== EMPTY && it.apply(stack) }

    override fun getValidItemStacksPacked(): IntList = current().validItemStacksPacked
}
