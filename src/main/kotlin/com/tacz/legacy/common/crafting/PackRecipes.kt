package com.tacz.legacy.common.crafting

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonSyntaxException
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.application.gunsmith.ModernMaterials
import com.tacz.legacy.common.config.MaterialSubstituteConfigRead
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZRecipeDefinition
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.inventory.InventoryCrafting
import net.minecraft.item.ItemStack
import net.minecraft.item.crafting.IRecipe
import net.minecraft.item.crafting.Ingredient
import net.minecraft.util.JsonUtils
import net.minecraft.util.ResourceLocation
import net.minecraft.world.World
import net.minecraftforge.common.crafting.JsonContext
import net.minecraftforge.common.util.RecipeMatcher
import net.minecraftforge.fml.common.Loader
import net.minecraftforge.fml.common.registry.ForgeRegistries
import net.minecraftforge.registries.IForgeRegistryEntry

/** 枪包 recipes 目录下的文件：枪械工作台的配方、普通工作台的配方，以及 1.12 用不了的其他配方 */
internal object PackRecipes {
    private const val GUN_SMITH_TYPE: String = "tacz:gun_smith_table_crafting"
    private const val SHAPED_TYPE: String = "minecraft:crafting_shaped"
    private const val SHAPELESS_TYPE: String = "minecraft:crafting_shapeless"

    /** 当前枪包的工作台配方；[problems] 是读不了的配方（包括不支持的种类）和原因 */
    internal class Crafting(val recipes: List<PackCraftingRecipe>, val problems: Map<ResourceLocation, RecipeProblem>)

    private var cachedSnapshot: TACZRuntimeSnapshot? = null
    private var cachedSubstituteRevision: Int = -1
    private var cached: Crafting = Crafting(emptyList(), emptyMap())

    internal fun isGunSmith(definition: TACZRecipeDefinition): Boolean = type(definition) == GUN_SMITH_TYPE

    /** 枪包重载或服务器同步后快照会换成新的对象，那时重新解析；替代物品的设置改变后也一样 */
    internal fun crafting(snapshot: TACZRuntimeSnapshot = TACZGunPackRuntimeRegistry.getSnapshot()): Crafting = synchronized(this) {
        val substituteRevision = MaterialSubstituteConfigRead.revision
        if (cachedSnapshot !== snapshot || cachedSubstituteRevision != substituteRevision) {
            cachedSnapshot = snapshot
            cachedSubstituteRevision = substituteRevision
            cached = parseAll(snapshot)
        }
        cached
    }

    /** 其他模组在启动过程中就查询过配方时，那时解析的结果里没有之后才登记的矿物词典物品，所以启动完成后重新解析 */
    internal fun onLoadComplete(): Unit = synchronized(this) { cachedSnapshot = null }

    private fun parseAll(snapshot: TACZRuntimeSnapshot): Crafting {
        val recipes = ArrayList<PackCraftingRecipe>()
        val problems = LinkedHashMap<ResourceLocation, RecipeProblem>()
        snapshot.recipes.values.filterNot(::isGunSmith).forEach { definition ->
            try {
                parse(definition)?.let(recipes::add)
            } catch (exception: Exception) {
                val problem = RecipeProblem(exception)
                problems[definition.id] = problem
                // 缺少材料的配方由 GunPackReport 汇总提示
                if (problem.missing.isEmpty()) {
                    TACZLegacy.logger.warn("Failed to parse gun pack recipe {}: {}", definition.id, problem.reason)
                }
            }
        }
        return Crafting(recipes, problems)
    }

    private fun type(definition: TACZRecipeDefinition): String {
        val type = definition.raw.get("type")?.takeIf(JsonElement::isJsonPrimitive)?.asString ?: GUN_SMITH_TYPE
        return if (':' in type) type else "minecraft:$type"
    }

    /** 条件不满足（例如没装某个模组）时返回 null */
    private fun parse(definition: TACZRecipeDefinition): PackCraftingRecipe? {
        val root = definition.raw
        val context = JsonContext(definition.id.namespace)
        val type = type(definition)
        if (type != SHAPED_TYPE && type != SHAPELESS_TYPE) {
            throw JsonSyntaxException("Unsupported recipe type '$type'")
        }
        if (!conditionsMet(root)) {
            return null
        }
        val result = PackIngredients.result(JsonUtils.getJsonObject(root, "result"), context)
        if (type == SHAPELESS_TYPE) {
            val ingredients = ingredients(JsonUtils.getJsonArray(root, "ingredients").toList(), context)
            if (ingredients.isEmpty() || ingredients.size > 9) {
                throw JsonSyntaxException("Shapeless recipe needs 1 to 9 ingredients, found ${ingredients.size}")
            }
            return PackCraftingRecipe(definition.id, ingredients, 0, 0, result)
        }
        val key = JsonUtils.getJsonObject(root, "key").entrySet()
        val keys = key.map { it.key }.zip(ingredients(key.map { it.value }, context)).toMap()
        val rows = trim(JsonUtils.getJsonArray(root, "pattern").map { it.asString })
        val width = rows.firstOrNull()?.length ?: 0
        if (width !in 1..3 || rows.size > 3) {
            throw JsonSyntaxException("Invalid pattern: must fit in a 3x3 grid")
        }
        val grid = rows.flatMap { row ->
            row.map { char ->
                if (char == ' ') Ingredient.EMPTY else keys[char.toString()] ?: throw JsonSyntaxException("Pattern references symbol '$char' but it's not defined in the key")
            }
        }
        return PackCraftingRecipe(definition.id, grid, width, rows.size, result)
    }

    /** 有游戏里没有的材料时不能当作空格子，否则少放材料也能合成；全部读完再抛出异常，好一次列出所有缺少的材料 */
    private fun ingredients(elements: List<JsonElement>, context: JsonContext): List<Ingredient> {
        val missing = LinkedHashSet<String>()
        val ingredients = elements.mapNotNull { element ->
            try {
                PackIngredients.parse(element, context).also { ingredient ->
                    if (ingredient.getMatchingStacks().isEmpty()) {
                        throw JsonSyntaxException("No item for ingredient $element")
                    }
                }
            } catch (exception: MissingItemException) {
                missing += exception.materials
                null
            }
        }
        return if (missing.isEmpty()) ingredients else throw MissingItemException(missing.toList())
    }

    /** 去掉四周的空行空列 */
    private fun trim(pattern: List<String>): List<String> {
        if (pattern.any { it.length != pattern.first().length }) {
            throw JsonSyntaxException("Invalid pattern: each row must be the same width")
        }
        val rows = pattern.dropWhile(String::isBlank).dropLastWhile(String::isBlank)
        val left = rows.minOfOrNull { row -> row.length - row.trimStart().length } ?: 0
        val right = rows.minOfOrNull { row -> row.length - row.trimEnd().length } ?: 0
        return rows.map { it.substring(left, it.length - right) }
    }

    /** 新版 Forge 的配方条件 */
    internal fun conditionsMet(root: JsonObject): Boolean =
        !root.has("conditions") || JsonUtils.getJsonArray(root, "conditions").all { condition(it.asJsonObject) }

    private fun condition(json: JsonObject): Boolean {
        fun values(): JsonArray = JsonUtils.getJsonArray(json, "values")
        return when (val type = JsonUtils.getString(json, "type")) {
            "forge:true" -> true
            "forge:false" -> false
            "forge:not" -> !condition(JsonUtils.getJsonObject(json, "value"))
            "forge:and" -> values().all { condition(it.asJsonObject) }
            "forge:or" -> values().any { condition(it.asJsonObject) }
            "forge:mod_loaded" -> Loader.isModLoaded(JsonUtils.getString(json, "modid"))
            "forge:item_exists" -> ResourceLocation(JsonUtils.getString(json, "item")).let { id ->
                ForgeRegistries.ITEMS.containsKey(id) || ModernMaterials.forMissingItem(id).isNotEmpty()
            }
            "forge:tag_empty" -> ModernTags.stacks(JsonUtils.getString(json, "tag")).isEmpty()
            else -> throw JsonSyntaxException("Unknown recipe condition '$type'")
        }
    }
}

/** 一个普通工作台配方；宽高为 0 表示无序 */
internal class PackCraftingRecipe(
    val id: ResourceLocation,
    val ingredients: List<Ingredient>,
    val width: Int,
    val height: Int,
    val output: ItemStack,
) {
    val isShapeless: Boolean get() = width == 0

    fun matches(inventory: InventoryCrafting): Boolean {
        if (isShapeless) {
            val stacks = (0 until inventory.sizeInventory).map(inventory::getStackInSlot).filterNot(ItemStack::isEmpty)
            return stacks.size == ingredients.size && RecipeMatcher.findMatches(stacks, ingredients) != null
        }
        for (left in 0..inventory.width - width) {
            for (top in 0..inventory.height - height) {
                if (matchesAt(inventory, left, top, mirrored = false) || matchesAt(inventory, left, top, mirrored = true)) {
                    return true
                }
            }
        }
        return false
    }

    private fun matchesAt(inventory: InventoryCrafting, left: Int, top: Int, mirrored: Boolean): Boolean {
        for (x in 0 until inventory.width) {
            for (y in 0 until inventory.height) {
                val column = x - left
                val row = y - top
                val expected = if (column in 0 until width && row in 0 until height) {
                    ingredients[(if (mirrored) width - 1 - column else column) + row * width]
                } else {
                    Ingredient.EMPTY
                }
                if (!expected.apply(inventory.getStackInRowAndColumn(x, y))) {
                    return false
                }
            }
        }
        return true
    }
}

/**
 * 游戏里只注册这一个配方，由它转给当前枪包的工作台配方。
 * 1.12 的配方表在启动后不能改动，而枪包可以重载，也可以由服务器下发。
 */
internal class PackCraftingDispatcher : IForgeRegistryEntry.Impl<IRecipe>(), IRecipe {
    private fun find(inventory: InventoryCrafting): PackCraftingRecipe? = PackRecipes.crafting().recipes.firstOrNull { it.matches(inventory) }

    /** 其他模组会在还没有世界的时候查询配方，见 [DyeableItemRecipe.matches] */
    override fun matches(inventory: InventoryCrafting, world: World?): Boolean = find(inventory) != null

    override fun getCraftingResult(inventory: InventoryCrafting): ItemStack = find(inventory)?.output?.copy() ?: ItemStack.EMPTY

    override fun canFit(width: Int, height: Int): Boolean = true

    /** 产物取决于枪包，和烟花等特殊配方一样不列在配方书里 */
    override fun getRecipeOutput(): ItemStack = ItemStack.EMPTY

    override fun isDynamic(): Boolean = true
}
