package com.tacz.legacy.common.application.gunsmith

import com.tacz.legacy.common.crafting.ModernItemNames
import net.minecraft.init.Blocks
import net.minecraft.init.Items
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.registry.ForgeRegistries

/**
 * 枪包配方里 1.12 没有的原版材料。
 * 装了回移植模组、游戏里有对应物品时用那个物品（矿物词典由调用方先查），否则换成 1.12 里相近的材料。
 * 1.12 里有、只是名字不同的物品见 [ModernItemNames]。
 */
internal object ModernMaterials {
    /** 键是新版本的物品路径 */
    private val SUBSTITUTES: Map<String, () -> ItemStack> = mapOf(
        "amethyst_shard" to { ItemStack(Items.QUARTZ) },
        "amethyst_block" to { ItemStack(Blocks.QUARTZ_BLOCK) },
        "shroomlight" to { ItemStack(Blocks.SEA_LANTERN) },
        "crying_obsidian" to { ItemStack(Blocks.OBSIDIAN) },
        "copper_ingot" to { ItemStack(Blocks.REDSTONE_BLOCK) },
        "copper_block" to { ItemStack(Blocks.REDSTONE_BLOCK) },
        "raw_iron" to { ItemStack(Blocks.IRON_ORE) },
        "raw_gold" to { ItemStack(Blocks.GOLD_ORE) },
        "raw_copper" to { ItemStack(Blocks.REDSTONE_ORE) },
        // 四块碎片合成一个下界合金锭，所以比凋灵骷髅头颅便宜
        "netherite_scrap" to { ItemStack(Items.GHAST_TEAR) },
        // 凋灵骷髅头颅
        "netherite_ingot" to { ItemStack(Items.SKULL, 1, 1) },
        // 九个锭；下界之星要三个凋灵骷髅头颅
        "netherite_block" to { ItemStack(Items.NETHER_STAR) },
        "deepslate" to { ItemStack(Blocks.STONE) },
        "cobbled_deepslate" to { ItemStack(Blocks.COBBLESTONE) },
        "polished_deepslate" to { ItemStack(Blocks.STONEBRICK) },
        "deepslate_bricks" to { ItemStack(Blocks.STONEBRICK) },
        "deepslate_tiles" to { ItemStack(Blocks.STONEBRICK) },
        "smooth_stone" to { ItemStack(Blocks.STONE) },
        "smooth_quartz" to { ItemStack(Blocks.QUARTZ_BLOCK) },
        "blackstone" to { ItemStack(Blocks.NETHERRACK) },
        "soul_soil" to { ItemStack(Blocks.SOUL_SAND) },
        "blue_ice" to { ItemStack(Blocks.PACKED_ICE) },
        "chain" to { ItemStack(Blocks.IRON_BARS) },
        "lantern" to { ItemStack(Blocks.GLOWSTONE) },
        "kelp" to { ItemStack(Blocks.VINE) },
        "dried_kelp" to { ItemStack(Blocks.VINE) },
        "music_disc_5" to { ItemStack(Items.RECORD_11) },
    )

    /** 物品标签对应的物品路径 */
    private val TAG_ITEMS: Map<String, String> = mapOf(
        "forge:gems/amethyst" to "amethyst_shard",
        "forge:ingots/copper" to "copper_ingot",
        "forge:storage_blocks/copper" to "copper_block",
        "forge:raw_materials/copper" to "raw_copper",
        "forge:ingots/netherite" to "netherite_ingot",
        "forge:storage_blocks/netherite" to "netherite_block",
        "minecraft:soul_fire_base_blocks" to "soul_soil",
    )

    /** 用拆开的单词也拼不出来的注册名 */
    private val ALIASES: Map<String, Set<String>> = mapOf(
        // Unseen's Nether Backport
        "crying_obsidian" to setOf("cryobi"),
    )

    /** 任何一个都可以用来制作；没有对应物品也没有替代材料时为空 */
    internal fun forTag(tagId: String): List<ItemStack> = TAG_ITEMS[tagId]?.let(::resolve).orEmpty()

    /**
     * 1.12 没有这个名字的原版物品时，可以代替它的物品（元数据也要一致）。
     * 名字没变的物品返回空（按正常配方解析）；没有对应物品也没有替代材料时同样为空。
     */
    internal fun forMissingItem(itemId: ResourceLocation): List<ItemStack> {
        if (itemId.namespace != "minecraft") {
            return emptyList()
        }
        ModernItemNames.renamed(itemId)?.let { return listOf(it) }
        return if (ForgeRegistries.ITEMS.containsKey(itemId)) emptyList() else resolve(itemId.path)
    }

    private fun resolve(path: String): List<ItemStack> =
        findBackports(path, ForgeRegistries.ITEMS).map(::ItemStack).ifEmpty { listOfNotNull(SUBSTITUTES[path]?.invoke()) }

    /** 回移植模组用自己的命名空间注册，写法可能是 crying_obsidian、cryingobsidian 或 block_copper；装了几个模组就可能有几个 */
    internal fun findBackports(path: String, items: Iterable<Item>): List<Item> {
        val words = path.split('_')
        val names = setOf(words.joinToString(""), words.reversed().joinToString("")) + ALIASES[path].orEmpty()
        return items.filter { item -> item.registryName?.path?.replace("_", "")?.lowercase() in names }
            .sortedBy { it.registryName.toString() }
    }
}
