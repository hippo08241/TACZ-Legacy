package com.tacz.legacy.integration.jei

import com.tacz.legacy.addon.durability.DurabilityRecipes
import com.tacz.legacy.client.gui.RecipeViewerHooks
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
import com.tacz.legacy.common.crafting.PackRecipes
import com.tacz.legacy.common.item.LegacyBlockItem
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import mezz.jei.api.IJeiRuntime
import mezz.jei.api.IModPlugin
import mezz.jei.api.IModRegistry
import mezz.jei.api.IRecipeRegistry
import mezz.jei.api.ISubtypeRegistry
import mezz.jei.api.JEIPlugin
import mezz.jei.api.recipe.IRecipeCategoryRegistration
import mezz.jei.api.recipe.IRecipeWrapper
import mezz.jei.api.recipe.IStackHelper
import mezz.jei.api.recipe.IVanillaRecipeFactory
import mezz.jei.api.recipe.VanillaRecipeCategoryUid
import net.minecraft.item.ItemStack

/**
 * JEI / HEI 兼容。
 *
 * 枪械、弹药、配件、弹药盒与工作台都只用一个物品 ID，具体种类保存在 NBT 中。
 * 不注册子类型时 JEI 会把它们全部当作同一个物品合并显示（列表中只剩一把枪/一种弹药）。
 * 另外为每种制作台注册一个配方分类，点“+”会在打开的制作台里选中该配方；
 * 还有四种查询页：配件能装在哪些枪上、枪能装哪些配件、枪用什么弹药、弹药能给哪些枪用（上游 GunModPlugin）。
 * 只有安装了 JEI/HEI 时该类才会被加载。
 */
@JEIPlugin
public class TACZJeiPlugin : IModPlugin {
    override fun registerItemSubtypes(subtypeRegistry: ISubtypeRegistry) {
        subtypeRegistry.registerSubtypeInterpreter(LegacyItems.MODERN_KINETIC_GUN) { stack ->
            LegacyItems.MODERN_KINETIC_GUN.getGunId(stack).toString()
        }
        subtypeRegistry.registerSubtypeInterpreter(LegacyItems.AMMO) { stack ->
            LegacyItems.AMMO.getAmmoId(stack).toString()
        }
        subtypeRegistry.registerSubtypeInterpreter(LegacyItems.ATTACHMENT) { stack ->
            LegacyItems.ATTACHMENT.getAttachmentId(stack).toString()
        }
        subtypeRegistry.registerSubtypeInterpreter(LegacyItems.AMMO_BOX) { stack ->
            ammoBoxSubtype(stack)
        }
        listOf(
            LegacyItems.GUN_SMITH_TABLE,
            LegacyItems.WORKBENCH_A,
            LegacyItems.WORKBENCH_B,
            LegacyItems.WORKBENCH_C,
        ).forEach { item: LegacyBlockItem ->
            subtypeRegistry.registerSubtypeInterpreter(item) { stack -> item.getBlockId(stack).toString() }
        }
    }

    private lateinit var stackHelper: IStackHelper
    private var categories: List<GunSmithTableCategory> = emptyList()
    private val shownRecipes = HashMap<String, List<GunSmithRecipeWrapper>>()
    private var shownCrafting: List<PackCraftingWrapper> = emptyList()
    private var shownRepairs: List<IRecipeWrapper> = emptyList()
    private lateinit var vanillaRecipes: IVanillaRecipeFactory
    private var queryCategories: List<QueryCategory> = emptyList()

    /** 各查询分类当前显示的页面；键是只含 ID 的查询数据 */
    private val shownQueries = HashMap<String, Map<Any, QueryWrapper>>()

    override fun registerCategories(registry: IRecipeCategoryRegistration) {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        categories = snapshot.blocks.keys.mapNotNull { blockId ->
            // 雕像等没有配方分类的方块不是制作台
            if (LegacyGunSmithingRuntime.tabsForBlock(blockId, snapshot).isEmpty()) {
                return@mapNotNull null
            }
            GunSmithTableCategory(registry.jeiHelpers.guiHelper, blockId, LegacyGunSmithingRuntime.createBlockIcon(snapshot, blockId))
        }
        queryCategories = QueryCategory.createAll(registry.jeiHelpers.guiHelper)
        registry.addRecipeCategories(*queryCategories.toTypedArray())
        registry.addRecipeCategories(*categories.toTypedArray())
    }

    override fun register(registry: IModRegistry) {
        stackHelper = registry.jeiHelpers.stackHelper
        vanillaRecipes = registry.jeiHelpers.vanillaRecipeFactory
        registry.addAdvancedGuiHandlers(*JeiGuiAreas.handlers)
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        categories.forEach { category ->
            shownRecipes[category.uid] = wrappers(category).also { registry.addRecipes(it, category.uid) }
            registry.addRecipeCatalyst(LegacyGunSmithingRuntime.createBlockIcon(snapshot, category.blockId), category.uid)
            registry.recipeTransferRegistry.addRecipeTransferHandler(
                GunSmithTableTransferHandler(category, registry.jeiHelpers.recipeTransferHandlerHelper()),
                category.uid,
            )
        }
        shownCrafting = craftingWrappers().also { registry.addRecipes(it, VanillaRecipeCategoryUid.CRAFTING) }
        shownRepairs = repairWrappers().also { registry.addRecipes(it, VanillaRecipeCategoryUid.ANVIL) }
        val queries = JeiQueryData.load(snapshot)
        queryCategories.forEach { category ->
            val wrappers = category.wrappers(queries)
            shownQueries[category.uid] = wrappers.associateBy(QueryWrapper::query)
            registry.addRecipes(wrappers, category.uid)
        }
    }

    override fun onRuntimeAvailable(runtime: IJeiRuntime) {
        RecipeViewerHooks.onRecipesChanged = { refreshRecipes(runtime.recipeRegistry) }
    }

    /** JEI 的分类只能在启动时注册；枪包变化后替换各分类里的配方 */
    private fun refreshRecipes(registry: IRecipeRegistry) {
        categories.forEach { category ->
            shownRecipes[category.uid].orEmpty().forEach { registry.hideRecipe(it, category.uid) }
            shownRecipes[category.uid] = wrappers(category).onEach { registry.addRecipe(it, category.uid) }
        }
        shownCrafting.forEach { registry.hideRecipe(it, VanillaRecipeCategoryUid.CRAFTING) }
        shownCrafting = craftingWrappers().onEach { registry.addRecipe(it, VanillaRecipeCategoryUid.CRAFTING) }
        shownRepairs.forEach { registry.hideRecipe(it, VanillaRecipeCategoryUid.ANVIL) }
        shownRepairs = repairWrappers().onEach { registry.addRecipe(it, VanillaRecipeCategoryUid.ANVIL) }
        refreshQueries(registry)
    }

    /** 只替换内容有变化的查询页：JEI 不能真正删除配方，隐藏的页面会一直占用内存 */
    private fun refreshQueries(registry: IRecipeRegistry) {
        val queries = JeiQueryData.load(TACZGunPackRuntimeRegistry.getSnapshot())
        queryCategories.forEach { category ->
            val shown = shownQueries[category.uid].orEmpty()
            val current = LinkedHashMap<Any, QueryWrapper>()
            category.wrappers(queries).forEach { wrapper ->
                current[wrapper.query] = shown[wrapper.query] ?: wrapper.also { registry.addRecipe(it, category.uid) }
            }
            shown.filterKeys { it !in current }.values.forEach { registry.hideRecipe(it, category.uid) }
            shownQueries[category.uid] = current
        }
    }

    private fun wrappers(category: GunSmithTableCategory): List<GunSmithRecipeWrapper> =
        LegacyGunSmithingRuntime.visibleRecipes(category.blockId, null, emptySet(), "", ItemStack.EMPTY, false)
            .map { GunSmithRecipeWrapper(it, stackHelper) }

    private fun craftingWrappers(): List<PackCraftingWrapper> = PackRecipes.crafting().recipes.map { PackCraftingWrapper.of(it, stackHelper) }

    /** 附加内容“耐久”：在铁砧上把用坏的枪和配件完全修好。没有启用时为空 */
    private fun repairWrappers(): List<IRecipeWrapper> = DurabilityRecipes.all().map { vanillaRecipes.createAnvilRecipe(it.broken, it.materials, listOf(it.repaired)) }

    private fun ammoBoxSubtype(stack: ItemStack): String {
        val item = LegacyItems.AMMO_BOX
        return when {
            item.isAllTypeCreative(stack) -> "all_type_creative"
            item.isCreative(stack) -> "creative"
            else -> "level_${item.getAmmoLevel(stack)}"
        }
    }
}
