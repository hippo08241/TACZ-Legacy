package com.tacz.legacy.common.crafting

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonSyntaxException
import com.tacz.legacy.common.application.gunsmith.ModernMaterials
import it.unimi.dsi.fastutil.ints.IntArrayList
import it.unimi.dsi.fastutil.ints.IntList
import net.minecraft.item.ItemStack
import net.minecraft.item.crafting.Ingredient
import net.minecraft.nbt.JsonToNBT
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTUtil
import net.minecraft.util.JsonUtils
import net.minecraft.util.ResourceLocation
import net.minecraftforge.common.crafting.CraftingHelper
import net.minecraftforge.common.crafting.JsonContext
import net.minecraftforge.fml.common.registry.ForgeRegistries
import net.minecraftforge.oredict.OreDictionary

/**
 * 按 1.20 的写法读取枪包配方里的材料和产物，换成 1.12 的物品。枪械工作台和普通工作台的配方都用它。
 * 带 data 的写法是 1.12 自己的格式，原样交给 Forge。
 */
internal object PackIngredients {
    /** 游戏里没有需要的物品时抛出 [MissingItemException]，格式错误时抛出其他异常 */
    internal fun parse(element: JsonElement, context: JsonContext): Ingredient {
        if (element.isJsonArray) {
            var missing: MissingItemException? = null
            // 几种材料里只要有一种存在就能制作
            val children = element.asJsonArray.mapNotNull { child ->
                try {
                    parse(child, context)
                } catch (exception: MissingItemException) {
                    missing = missing ?: exception
                    null
                }
            }
            return children.singleOrNull() ?: if (children.isEmpty()) throw missing ?: JsonSyntaxException("Item array cannot be empty") else AnyIngredient(children)
        }
        if (!element.isJsonObject) {
            return CraftingHelper.getIngredient(element, context)
        }
        val obj = element.asJsonObject
        return when (JsonUtils.getString(obj, "type", "minecraft:item")) {
            "forge:partial_nbt" -> partialNbt(obj, context)
            "forge:nbt" -> CraftingHelper.getIngredient(legacyStack(obj).apply { addProperty("type", "minecraft:item_nbt") }, context)
            "minecraft:item" -> when {
                obj.has("tag") -> JsonUtils.getString(obj, "tag").let { tag ->
                    val stacks = ModernTags.stacks(tag).ifEmpty { throw MissingItemException(listOf(ModernMaterials.tagMaterial(tag)), isTag = true) }
                    Ingredient.fromStacks(*stacks.toTypedArray())
                }
                obj.has("item") && !obj.has("data") -> items(JsonUtils.getString(obj, "item"), context)?.let { Ingredient.fromStacks(*it.toTypedArray()) }
                    ?: CraftingHelper.getIngredient(obj, context)
                else -> CraftingHelper.getIngredient(obj, context)
            }
            else -> CraftingHelper.getIngredient(obj, context)
        }
    }

    /** 产物：item、count、nbt。产物不用替代物品 */
    internal fun result(obj: JsonObject, context: JsonContext): ItemStack = CraftingHelper.getItemStack(legacyStack(obj), context)

    /** 新版的物品名可以代表 1.12 的哪些物品；其他模组的物品返回 null，按 Forge 的规则处理 */
    private fun items(name: String, context: JsonContext): List<ItemStack>? {
        val id = ResourceLocation(context.appendModId(name))
        val replaced = ModernMaterials.forMissingItem(id)
        if (replaced.isNotEmpty()) {
            return replaced
        }
        val item = ForgeRegistries.ITEMS.takeIf { it.containsKey(id) }?.getValue(id) ?: throw MissingItemException(listOf(id.toString()))
        if (id.namespace != "minecraft") {
            return null
        }
        // 新版只比较物品，用旧了的工具和盔甲也能当材料
        return listOf(ItemStack(item, 1, if (item.isDamageable) OreDictionary.WILDCARD_VALUE else 0))
    }

    /** 新版 Forge 的 PartialNBTIngredient：item 或 items，加上必须带有的 NBT */
    private fun partialNbt(obj: JsonObject, context: JsonContext): Ingredient {
        val names = if (obj.has("item")) listOf(JsonUtils.getString(obj, "item")) else JsonUtils.getJsonArray(obj, "items").map { it.asString }
        val nbt = obj.get("nbt") ?: throw JsonSyntaxException("Missing nbt, expected to find a String or JsonObject")
        val tag = JsonToNBT.getTagFromJson(if (nbt.isJsonObject) CraftingHelper.GSON.toJson(nbt) else JsonUtils.getString(nbt, "nbt"))
        val stacks = names.flatMap { name ->
            items(name, context) ?: listOf(CraftingHelper.getItemStack(JsonObject().apply { addProperty("item", name) }, context))
        }
        return PartialNbtIngredient(stacks, tag)
    }

    /** 把 item 换成 1.12 的名字和元数据，其他字段不变 */
    private fun legacyStack(obj: JsonObject): JsonObject {
        val copy = JsonObject().apply { obj.entrySet().forEach { (key, value) -> add(key, value) } }
        if (!obj.has("item") || obj.has("data")) {
            return copy
        }
        val id = ResourceLocation(JsonUtils.getString(obj, "item"))
        val stack = ModernMaterials.sameItem(id).firstOrNull()
            ?: ForgeRegistries.ITEMS.getValue(id)?.takeIf { id.namespace == "minecraft" }?.let(::ItemStack)
            ?: return copy
        copy.addProperty("item", stack.item.registryName.toString())
        copy.addProperty("data", stack.metadata)
        return copy
    }
}

/** 需要的材料在游戏里不存在，也没有设置替代物品。[materials] 可以直接写进设置 MaterialSubstitutes */
internal class MissingItemException(val materials: List<String>, val isTag: Boolean = false) :
    JsonParseException("No item for ingredient ${materials.joinToString()}")

/** 配方用不了的原因；[missing] 是游戏里没有的材料，因为别的原因用不了时为空 */
internal class RecipeProblem(val reason: String, val missing: List<String> = emptyList()) {
    internal constructor(exception: Exception) : this(exception.message ?: exception.toString(), (exception as? MissingItemException)?.materials.orEmpty())
}

/** 物品相同，并且带有要求的 NBT（可以有更多）；比较规则与新版的 NbtUtils.compareNbt 相同 */
internal class PartialNbtIngredient(stacks: List<ItemStack>, private val tag: NBTTagCompound) :
    Ingredient(*stacks.map { stack -> stack.copy().apply { tagCompound = tag.copy() } }.toTypedArray()) {
    override fun apply(stack: ItemStack?): Boolean = super.apply(stack) && NBTUtil.areNBTEquals(tag, stack?.tagCompound, true)

    /** 只看物品编号分不出是哪种弹药或枪，无序配方必须逐个比较 */
    override fun isSimple(): Boolean = false
}

/** 数组写法：满足其中一个即可（Forge 的 CompoundIngredient 不能在外部创建） */
internal class AnyIngredient(private val children: List<Ingredient>) : Ingredient(0) {
    private val stacks: Array<ItemStack> by lazy { children.flatMap { it.getMatchingStacks().asList() }.toTypedArray() }
    private val packed: IntList by lazy { IntArrayList(children.flatMap { it.validItemStacksPacked }.sorted()) }

    // Kotlin 里写 .matchingStacks 会读到 Ingredient 的字段，矿物词典材料的字段是空的，必须调用 getter
    override fun getMatchingStacks(): Array<ItemStack> = stacks

    override fun apply(stack: ItemStack?): Boolean = stack != null && children.any { it.apply(stack) }

    override fun getValidItemStacksPacked(): IntList = packed

    override fun isSimple(): Boolean = children.all(Ingredient::isSimple)
}
