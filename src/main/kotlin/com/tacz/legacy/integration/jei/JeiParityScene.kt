package com.tacz.legacy.integration.jei

import mezz.jei.api.IJeiRuntime
import mezz.jei.api.recipe.IFocus
import net.minecraft.item.ItemStack

/** 截图工具用：打开某个物品的配方页。只在装了 JEI/HEI 的测试客户端里调用 */
internal object JeiParityScene {
    fun showRecipes(output: ItemStack) {
        val runtime = Class.forName("mezz.jei.Internal").getMethod("getRuntime").invoke(null) as IJeiRuntime
        runtime.recipesGui.show(runtime.recipeRegistry.createFocus(IFocus.Mode.OUTPUT, output))
    }
}
