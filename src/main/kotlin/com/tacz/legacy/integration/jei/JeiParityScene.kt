package com.tacz.legacy.integration.jei

import com.tacz.legacy.TACZLegacy
import mezz.jei.api.IJeiRuntime
import mezz.jei.api.recipe.IFocus
import mezz.jei.api.recipe.IRecipeCategory
import net.minecraft.item.ItemStack

/** 截图工具用：打开某个物品的配方页。只在装了 JEI/HEI 的测试客户端里调用 */
internal object JeiParityScene {
    fun showRecipes(output: ItemStack) {
        val runtime = Class.forName("mezz.jei.Internal").getMethod("getRuntime").invoke(null) as IJeiRuntime
        runtime.recipesGui.show(runtime.recipeRegistry.createFocus(IFocus.Mode.OUTPUT, output))
    }

    /** 打开 [output] 的配方页并翻到指定的查询分类 */
    fun showQuery(output: ItemStack, category: String) {
        showRecipes(output)
        val gui = (Class.forName("mezz.jei.Internal").getMethod("getRuntime").invoke(null) as IJeiRuntime).recipesGui
        val logic = gui.javaClass.getDeclaredField("logic").apply { isAccessible = true }.get(gui)
        val logicType = Class.forName("mezz.jei.gui.recipes.IRecipeGuiLogic")
        repeat(MAX_CATEGORIES) {
            val selected = logicType.getMethod("getSelectedRecipeCategory").invoke(logic) as IRecipeCategory<*>
            if (selected.uid == "${TACZLegacy.MOD_ID}.$category") return
            logicType.getMethod("nextRecipeCategory").invoke(logic)
        }
        TACZLegacy.logger.error("[FocusedSmoke] JEI_CATEGORY_MISSING {}", category)
    }

    /** 往书签里加满 [items]，用来检查书签列表是否避开创造模式的枪包筛选 */
    fun bookmark(items: List<ItemStack>) {
        val overlay = (Class.forName("mezz.jei.Internal").getMethod("getRuntime").invoke(null) as IJeiRuntime).bookmarkOverlay
        val list = generateSequence<Class<*>>(overlay.javaClass) { it.superclass }.flatMap { it.declaredFields.asSequence() }
            .first { it.type.simpleName == "BookmarkList" }.apply { isAccessible = true }.get(overlay)
        val add = list.javaClass.methods.first { it.name == "add" && it.parameterCount == 1 }
        items.forEach { add.invoke(list, it) }
    }

    private const val MAX_CATEGORIES: Int = 16
}
