package com.tacz.legacy.common.crafting

import com.tacz.legacy.common.application.gunsmith.ModernMaterials
import java.util.Locale
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.registry.ForgeRegistries
import net.minecraftforge.oredict.OreDictionary

/** 枪包配方里的物品标签（1.13 起）。1.12 没有标签：依次查矿物词典、原版物品表、回移植物品与替代材料。 */
internal object ModernTags {
    /** 不能按 [FOLDERS] 的规则换算的标签 */
    private val ORE_NAMES: Map<String, String> = mapOf(
        "minecraft:logs" to "logWood", "minecraft:logs_that_burn" to "logWood", "minecraft:planks" to "plankWood",
        "minecraft:wooden_slabs" to "slabWood", "minecraft:wooden_stairs" to "stairWood", "minecraft:wooden_fences" to "fenceWood",
        "minecraft:wooden_doors" to "doorWood", "minecraft:fence_gates" to "fenceGateWood", "minecraft:saplings" to "treeSapling",
        "minecraft:leaves" to "treeLeaves", "minecraft:sand" to "sand", "minecraft:music_discs" to "record", "minecraft:wool" to "blockWool",
        "minecraft:stone_crafting_materials" to "cobblestone", "minecraft:stone_tool_materials" to "cobblestone",
        "forge:rods/wooden" to "stickWood", "forge:glass" to "blockGlass", "forge:glass_panes" to "paneGlass", "forge:chests" to "chest",
        "forge:dyes" to "dye", "forge:nether_stars" to "netherStar", "forge:end_stones" to "endstone", "forge:ender_pearls" to "enderpearl",
        "forge:cobblestone/normal" to "cobblestone", "forge:bookshelves" to "bookshelf",
    )

    /** 标签的目录 → 矿物词典名的前缀，后面接大写开头的材料名 */
    private val FOLDERS: Map<String, String> = mapOf(
        "storage_blocks" to "block", "glass" to "blockGlass", "glass_panes" to "paneGlass", "rods" to "stick", "raw_materials" to "ore",
    )

    /** 矿物词典没有的标签；写法是“名字@元数据”，元数据 * 表示全部 */
    private val ITEMS: Map<String, List<String>> = mapOf(
        "forge:gunpowder" to listOf("gunpowder"),
        "forge:leather" to listOf("leather"),
        "forge:rods/blaze" to listOf("blaze_rod"),
        "forge:heads" to listOf("skull@*"),
        "forge:mushrooms" to listOf("brown_mushroom", "red_mushroom"),
        "forge:seeds" to listOf("wheat_seeds", "melon_seeds", "pumpkin_seeds", "beetroot_seeds"),
        "forge:cobblestone/mossy" to listOf("mossy_cobblestone"),
        "minecraft:wool" to listOf("wool@*"),
        "minecraft:wool_carpets" to listOf("carpet@*"),
        "minecraft:coals" to listOf("coal@*"),
        "minecraft:anvil" to listOf("anvil@*"),
        "minecraft:beds" to listOf("bed@*"),
        "minecraft:banners" to listOf("banner@*"),
        "minecraft:boats" to listOf("boat", "spruce_boat", "birch_boat", "jungle_boat", "acacia_boat", "dark_oak_boat"),
        "minecraft:signs" to listOf("sign"),
        "minecraft:dirt" to listOf("dirt@*", "grass"),
        "minecraft:stone_bricks" to listOf("stonebrick@*"),
        "minecraft:walls" to listOf("cobblestone_wall@*"),
        "minecraft:terracotta" to listOf("hardened_clay", "stained_hardened_clay@*"),
        "minecraft:soul_fire_base_blocks" to listOf("soul_sand"),
        "minecraft:small_flowers" to listOf("yellow_flower", "red_flower@*"),
        "minecraft:tall_flowers" to listOf("double_plant@0", "double_plant@1", "double_plant@4", "double_plant@5"),
        "minecraft:flowers" to listOf("yellow_flower", "red_flower@*", "double_plant@0", "double_plant@1", "double_plant@4", "double_plant@5"),
        "minecraft:fishes" to listOf("fish@*", "cooked_fish@*"),
        "minecraft:arrows" to listOf("arrow", "tipped_arrow", "spectral_arrow"),
        "minecraft:rails" to listOf("rail", "golden_rail", "detector_rail", "activator_rail"),
        "minecraft:wooden_buttons" to listOf("wooden_button"),
        "minecraft:buttons" to listOf("wooden_button", "stone_button"),
        "minecraft:wooden_pressure_plates" to listOf("wooden_pressure_plate"),
        "minecraft:wooden_trapdoors" to listOf("trapdoor"),
        "minecraft:trapdoors" to listOf("trapdoor", "iron_trapdoor"),
    )

    /** 任何一个都可以用来制作；什么都找不到时为空 */
    internal fun stacks(tagId: String): List<ItemStack> {
        val ores = oreNames(tagId).firstNotNullOfOrNull { name -> OreDictionary.getOres(name, false).takeIf { it.isNotEmpty() } }
        if (ores != null) {
            return ores.map(ItemStack::copy)
        }
        val items = ITEMS[tagId].orEmpty().mapNotNull(::stack)
        return items.ifEmpty { ModernMaterials.forTag(tagId) }
    }

    /** 可能对应的矿物词典名，按优先顺序 */
    internal fun oreNames(tagId: String): List<String> {
        ORE_NAMES[tagId]?.let { return listOf(it) }
        val path = tagId.removePrefix("forge:").takeIf { it != tagId } ?: return emptyList()
        if ('/' !in path) {
            // bones → bone、slimeballs → slimeball；gravel、string 等名字没变
            return listOf(path, singular(path)).distinct()
        }
        val folder = path.substringBefore('/')
        val material = path.substringAfter('/').split('/', '_', '-')
            .filter(String::isNotBlank)
            .joinToString(separator = "") { word -> word.replaceFirstChar { it.titlecase(Locale.ROOT) } }
        return listOfNotNull(FOLDERS[folder], singular(folder)).map { it + material }.distinct()
    }

    private fun singular(word: String): String = when {
        word.endsWith("ies") -> word.dropLast(3) + "y"
        word.endsWith("s") -> word.dropLast(1)
        else -> word
    }

    private fun stack(text: String): ItemStack? {
        val item = ForgeRegistries.ITEMS.getValue(ResourceLocation("minecraft", text.substringBefore('@'))) ?: return null
        val meta = text.substringAfter('@', "0")
        return ItemStack(item, 1, if (meta == "*") OreDictionary.WILDCARD_VALUE else meta.toInt())
    }
}
