package com.tacz.legacy.common.application.gunsmith

import net.minecraft.init.Blocks
import net.minecraft.init.Items
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.registry.ForgeRegistries

/**
 * 枪包配方里 1.12 没有的原版材料。
 * 装了回移植模组、游戏里有对应物品时用那个物品（矿物词典由调用方先查），否则换成 1.12 里相近的材料。
 */
internal object ModernMaterials {
    /** 键是新版本的物品路径 */
    private val SUBSTITUTES: Map<String, () -> ItemStack> = mapOf(
        "amethyst_shard" to { ItemStack(Items.QUARTZ) },
        "shroomlight" to { ItemStack(Blocks.SEA_LANTERN) },
        "crying_obsidian" to { ItemStack(Blocks.OBSIDIAN) },
        "copper_ingot" to { ItemStack(Blocks.REDSTONE_BLOCK) },
        "copper_block" to { ItemStack(Blocks.REDSTONE_BLOCK) },
        // 凋灵骷髅头颅
        "netherite_ingot" to { ItemStack(Items.SKULL, 1, 1) },
    )

    /** 物品标签对应的物品路径 */
    private val TAG_ITEMS: Map<String, String> = mapOf(
        "forge:gems/amethyst" to "amethyst_shard",
        "forge:ingots/copper" to "copper_ingot",
        "forge:storage_blocks/copper" to "copper_block",
        "forge:ingots/netherite" to "netherite_ingot",
    )

    /** 用拆开的单词也拼不出来的注册名 */
    private val ALIASES: Map<String, Set<String>> = mapOf(
        // Unseen's Nether Backport
        "crying_obsidian" to setOf("cryobi"),
    )

    /** 任何一个都可以用来制作；没有对应物品也没有替代材料时为空 */
    internal fun forTag(tagId: String): List<ItemStack> = TAG_ITEMS[tagId]?.let(::resolve).orEmpty()

    /** 已注册的物品返回空（按正常配方解析）；没有对应物品也没有替代材料时同样为空 */
    internal fun forMissingItem(itemId: ResourceLocation): List<ItemStack> =
        if (itemId.namespace != "minecraft" || ForgeRegistries.ITEMS.containsKey(itemId)) emptyList() else resolve(itemId.path)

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
