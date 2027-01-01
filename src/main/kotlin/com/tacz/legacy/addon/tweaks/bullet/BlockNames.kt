package com.tacz.legacy.addon.tweaks.bullet

import com.google.gson.JsonParseException
import com.tacz.legacy.common.crafting.ModernItemNames
import com.tacz.legacy.common.crafting.ModernTags
import net.minecraft.block.Block
import net.minecraft.block.properties.IProperty
import net.minecraft.block.state.IBlockState
import net.minecraft.init.Blocks
import net.minecraft.init.Items
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.registry.ForgeRegistries
import net.minecraftforge.oredict.OreDictionary

/** 把 1.20.1 的方块名、方块状态和方块标签换成 1.12 的 */
internal object BlockNames {
    /** 1.12 里同一种方块的其他注册名（双层台阶、点亮的状态等） */
    private val SIBLINGS: Map<String, List<String>> = mapOf(
        "stone_slab" to listOf("double_stone_slab"),
        "stone_slab2" to listOf("double_stone_slab2"),
        "wooden_slab" to listOf("double_wooden_slab"),
        "purpur_slab" to listOf("purpur_double_slab"),
        "furnace" to listOf("lit_furnace"),
        "redstone_lamp" to listOf("lit_redstone_lamp"),
        "redstone_ore" to listOf("lit_redstone_ore"),
        "redstone_torch" to listOf("unlit_redstone_torch"),
        "daylight_detector" to listOf("daylight_detector_inverted"),
        "repeater" to listOf("unpowered_repeater", "powered_repeater"),
        "comparator" to listOf("unpowered_comparator", "powered_comparator"),
        "sign" to listOf("standing_sign", "wall_sign"),
        "banner" to listOf("standing_banner", "wall_banner"),
    )

    /** 这些方块的颜色或种类存在方块实体里，只按方块判断 */
    private val TILE_ENTITY_VARIANTS: Set<String> = setOf("bed", "banner", "skull", "sign")

    /** 工具标签 `minecraft:mineable/<工具>` 与 1.12 的工具类别同名 */
    private const val MINEABLE: String = "minecraft:mineable/"
    private val NEEDED_TIERS: Map<String, Int> = mapOf(
        "minecraft:needs_stone_tool" to 1, "minecraft:needs_iron_tool" to 2, "minecraft:needs_diamond_tool" to 3,
    )
    private val TIERS: Map<String, Int> = mapOf("wood" to 0, "gold" to 0, "stone" to 1, "iron" to 2, "diamond" to 3, "netherite" to 4)

    /** 工具等级 → 1.12 的采掘等级 */
    fun tier(name: String): Int = TIERS[name.removePrefix("minecraft:")] ?: unknown("tier", name)

    /** 判断一个方块状态是不是 [name]（`#` 开头为标签）。1.12 没有的方块永远不成立 */
    fun matcher(name: String): (IBlockState) -> Boolean =
        if (name.startsWith("#")) tagMatcher(ResourceLocation(name.substring(1)), BulletRules::blockTag) else blockMatcher(ResourceLocation(name))

    private fun blockMatcher(id: ResourceLocation): (IBlockState) -> Boolean {
        val (path, meta) = ModernItemNames.legacy(id)?.let { (old, meta) -> old to meta.takeIf { old !in TILE_ENTITY_VARIANTS } } ?: (id.path to null)
        val blocks = (listOf(path) + SIBLINGS[path].orEmpty().takeIf { id.namespace == "minecraft" }.orEmpty())
            .mapNotNull { ResourceLocation(id.namespace, it).let(::block) }.toSet()
        return { state -> state.block in blocks && (meta == null || state.block.damageDropped(state) == meta) }
    }

    private fun block(id: ResourceLocation): Block? = if (ForgeRegistries.BLOCKS.containsKey(id)) ForgeRegistries.BLOCKS.getValue(id) else null

    /** 枪包自带的标签，加上原版与 Forge 标签在 1.12 里的对应物；每种方块状态只判断一次 */
    internal fun tagMatcher(tag: ResourceLocation, packTag: (ResourceLocation) -> List<String>, visited: Set<ResourceLocation> = emptySet()): (IBlockState) -> Boolean {
        if (tag in visited) {
            return { false }
        }
        val parts = ArrayList<(IBlockState) -> Boolean>()
        packTag(tag).mapTo(parts) { entry ->
            if (entry.startsWith("#")) tagMatcher(ResourceLocation(entry.substring(1)), packTag, visited + tag) else blockMatcher(ResourceLocation(entry))
        }
        val name = tag.toString()
        when {
            name.startsWith(MINEABLE) -> name.removePrefix(MINEABLE).let { tool -> parts += { it.block.getHarvestTool(it) == tool } }
            name in NEEDED_TIERS -> NEEDED_TIERS.getValue(name).let { level -> parts += { it.block.getHarvestLevel(it) == level } }
        }
        val items = ModernTags.existing(name).groupBy({ it.item }, { it.metadata })
        if (items.isNotEmpty()) {
            parts += { state ->
                val item = Item.getItemFromBlock(state.block)
                val metas = if (item === Items.AIR) null else items[item]
                metas != null && (OreDictionary.WILDCARD_VALUE in metas || state.block.damageDropped(state) in metas)
            }
        }
        val known = HashMap<IBlockState, Boolean>()
        return { state -> known.getOrPut(state) { parts.any { it(state) } } }
    }

    /** 1.12 的注册名与对应的新名字，用于正则表达式 */
    fun allNames(state: IBlockState): List<String> {
        val id = state.block.registryName ?: return emptyList()
        return listOf(id.toString()) + ModernItemNames.modern(id, state.block.damageDropped(state)).map { "minecraft:$it" }
    }

    /** `minecraft:furnace[facing=east]`。1.12 没有的方块报错，没有的属性忽略 */
    fun state(text: String): IBlockState {
        val id = ResourceLocation(text.substringBefore('[').substringBefore('{').trim())
        val (path, meta) = ModernItemNames.legacy(id) ?: (id.path to 0)
        val block = block(ResourceLocation(id.namespace, path)) ?: throw JsonParseException("Minecraft 1.12 has no block '$id'")
        var state = withMeta(block, meta)
        text.substringAfter('[', "").substringBefore(']').split(',').filter { '=' in it }.forEach { entry ->
            state = withProperty(state, entry.substringBefore('=').trim(), entry.substringAfter('=').trim())
        }
        return state
    }

    /** 物品粒子用的物品 */
    fun item(text: String): ItemStack {
        val id = ResourceLocation(text.substringBefore('{'))
        val (path, meta) = ModernItemNames.legacy(id) ?: (id.path to 0)
        val item = ForgeRegistries.ITEMS.getValue(ResourceLocation(id.namespace, path)) ?: throw JsonParseException("Minecraft 1.12 has no item '$id'")
        return ItemStack(item, 1, meta)
    }

    /** 掉落元数据为 [meta] 的状态：在默认状态上改一个属性就能得到 */
    private fun withMeta(block: Block, meta: Int): IBlockState {
        val default = block.defaultState
        if (block === Blocks.AIR || block.damageDropped(default) == meta) {
            return default
        }
        for (property in default.propertyKeys) {
            for (value in property.allowedValues) {
                val state = with(default, property, value)
                if (block.damageDropped(state) == meta) return state
            }
        }
        return default
    }

    internal fun withProperty(state: IBlockState, name: String, value: String): IBlockState {
        val property = state.propertyKeys.firstOrNull { it.getName() == name } ?: return state
        return parse(property, value)?.let { with(state, property, it) } ?: return state
    }

    internal fun parse(property: IProperty<*>, value: String): Comparable<*>? = property.parseValue(value).orNull()

    @Suppress("UNCHECKED_CAST")
    private fun with(state: IBlockState, property: IProperty<*>, value: Comparable<*>): IBlockState =
        state.withProperty(property as IProperty<Comparable<Any>>, value as Comparable<Any>)
}
