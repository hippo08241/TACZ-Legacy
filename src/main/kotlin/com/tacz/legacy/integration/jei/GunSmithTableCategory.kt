package com.tacz.legacy.integration.jei

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithRecipe
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
import com.tacz.legacy.common.inventory.GunSmithTableContainer
import mezz.jei.api.IGuiHelper
import mezz.jei.api.gui.IDrawable
import mezz.jei.api.gui.IRecipeLayout
import mezz.jei.api.ingredients.IIngredients
import mezz.jei.api.ingredients.VanillaTypes
import mezz.jei.api.recipe.IRecipeCategory
import mezz.jei.api.recipe.IRecipeWrapper
import mezz.jei.api.recipe.IStackHelper
import mezz.jei.api.recipe.transfer.IRecipeTransferError
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler
import mezz.jei.api.recipe.transfer.IRecipeTransferHandlerHelper
import net.minecraft.client.resources.I18n
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import java.util.WeakHashMap

/** 一个制作台配方；每种材料的数量写在物品堆叠上 */
internal class GunSmithRecipeWrapper(val recipe: LegacyGunSmithRecipe, stackHelper: IStackHelper) : IRecipeWrapper {
    private val inputs: List<List<ItemStack>> = recipe.materials.map { material ->
        stackHelper.toItemStackList(material.ingredient).map { stack -> stack.copy().apply { count = material.count } }
    }

    /** 内容相同的配方相等，见 [RecipePages] */
    val content: Any
        get() = listOf(
            recipe.id, recipe.group, recipe.scripted, recipe.scriptBlockId,
            contentOf(recipe.result), inputs.map { it.map(::contentOf) },
        )

    override fun getIngredients(ingredients: IIngredients) {
        ingredients.setInputLists(VanillaTypes.ITEM, inputs)
        ingredients.setOutput(VanillaTypes.ITEM, recipe.result)
    }
}

/** 每种制作台一个分类，布局与上游 GunSmithTableCategory 相同 */
internal class GunSmithTableCategory(
    guiHelper: IGuiHelper,
    val blockId: ResourceLocation,
    table: ItemStack,
) : IRecipeCategory<GunSmithRecipeWrapper> {
    private val title: String = table.displayName
    private val background: IDrawable = guiHelper.createBlankDrawable(160, 40)
    private val slot: IDrawable = guiHelper.slotDrawable
    private val icon: IDrawable = guiHelper.createDrawableIngredient(table)

    /** 转移配方时 JEI 只给出布局，要靠它找回配方 */
    private val shownRecipes = WeakHashMap<IRecipeLayout, LegacyGunSmithRecipe>()

    fun recipeOf(layout: IRecipeLayout): LegacyGunSmithRecipe? = shownRecipes[layout]

    override fun getUid(): String = uid(blockId)

    override fun getTitle(): String = title

    override fun getModName(): String = TACZLegacy.MOD_NAME

    override fun getBackground(): IDrawable = background

    override fun getIcon(): IDrawable = icon

    override fun setRecipe(layout: IRecipeLayout, wrapper: GunSmithRecipeWrapper, ingredients: IIngredients) {
        shownRecipes[layout] = wrapper.recipe
        val stacks = layout.itemStacks
        // 坐标是槽位背景的左上角，物品在其内 1 像素
        stacks.init(0, false, 2, 11)
        val count = wrapper.recipe.materials.size
        repeat(count) { index ->
            val y = if (count <= COLUMNS) 11 else 1 + index / COLUMNS * 20
            stacks.init(index + 1, true, 34 + index % COLUMNS * 20, y)
        }
        repeat(count + 1) { index -> stacks.setBackground(index, slot) }
        stacks.set(ingredients)
    }

    internal companion object {
        private const val COLUMNS: Int = 6

        fun uid(blockId: ResourceLocation): String = "${TACZLegacy.MOD_ID}.gun_smith_table.${blockId.toString().replace(':', '_')}"
    }
}

/** 点击 JEI 的“+”：制作台直接用背包里的材料，所以只是在制作台界面选中这个配方（上游 GunSmithTableTransferHandler） */
internal class GunSmithTableTransferHandler(
    private val category: GunSmithTableCategory,
    private val helper: IRecipeTransferHandlerHelper,
) : IRecipeTransferHandler<GunSmithTableContainer> {
    override fun getContainerClass(): Class<GunSmithTableContainer> = GunSmithTableContainer::class.java

    override fun transferRecipe(
        container: GunSmithTableContainer,
        recipeLayout: IRecipeLayout,
        player: EntityPlayer,
        maxTransfer: Boolean,
        doTransfer: Boolean,
    ): IRecipeTransferError? {
        val recipe = category.recipeOf(recipeLayout) ?: return helper.createInternalError()
        if (!LegacyGunSmithingRuntime.isVisibleForWorkbench(recipe, container.blockId)) {
            return helper.createUserErrorWithTooltip(I18n.format("jei.tacz.gun_smith_table.recipe_unavailable"))
        }
        if (doTransfer) {
            // JEI 随后会重新打开制作台界面，那时再选中
            container.requestedRecipe = recipe.id
        }
        return null
    }
}
