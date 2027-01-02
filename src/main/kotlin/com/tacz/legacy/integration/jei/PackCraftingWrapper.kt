package com.tacz.legacy.integration.jei

import com.tacz.legacy.common.crafting.PackCraftingRecipe
import mezz.jei.api.ingredients.IIngredients
import mezz.jei.api.ingredients.VanillaTypes
import mezz.jei.api.recipe.IStackHelper
import mezz.jei.api.recipe.wrapper.ICraftingRecipeWrapper
import mezz.jei.api.recipe.wrapper.IShapedCraftingRecipeWrapper
import net.minecraft.util.ResourceLocation

/** 枪包自带的工作台配方，显示在 JEI 的原版合成分类里 */
internal open class PackCraftingWrapper(private val recipe: PackCraftingRecipe, private val stackHelper: IStackHelper) : ICraftingRecipeWrapper {
    /** 内容相同的配方相等，见 [RecipePages] */
    val content: Any
        get() = listOf(
            recipe.id, recipe.width, recipe.height, contentOf(recipe.output),
            recipe.ingredients.map { stackHelper.toItemStackList(it).map(::contentOf) },
        )

    override fun getIngredients(ingredients: IIngredients) {
        ingredients.setInputLists(VanillaTypes.ITEM, recipe.ingredients.map { stackHelper.toItemStackList(it) })
        ingredients.setOutput(VanillaTypes.ITEM, recipe.output)
    }

    override fun getRegistryName(): ResourceLocation = recipe.id

    private class Shaped(private val recipe: PackCraftingRecipe, stackHelper: IStackHelper) :
        PackCraftingWrapper(recipe, stackHelper), IShapedCraftingRecipeWrapper {
        override fun getWidth(): Int = recipe.width

        override fun getHeight(): Int = recipe.height
    }

    internal companion object {
        fun of(recipe: PackCraftingRecipe, stackHelper: IStackHelper): PackCraftingWrapper =
            if (recipe.isShapeless) PackCraftingWrapper(recipe, stackHelper) else Shaped(recipe, stackHelper)
    }
}
