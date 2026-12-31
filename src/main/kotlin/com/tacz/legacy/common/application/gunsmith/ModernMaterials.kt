package com.tacz.legacy.common.application.gunsmith

import com.tacz.legacy.common.config.MaterialSubstituteConfigRead
import com.tacz.legacy.common.crafting.ModernItemNames
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.registry.ForgeRegistries
import net.minecraftforge.oredict.OreDictionary

/**
 * 枪包配方里 1.12 没有的材料。
 * 装了回移植模组、游戏里有对应物品时只用那个物品（矿物词典由调用方先查），否则用设置 MaterialSubstitutes 里写的替代物品。
 * 默认设置只包含上游默认枪包需要的材料；都没有时这个配方做不出来，由 GunPackReport 提示。
 */
internal object ModernMaterials {
    /** 物品标签对应的物品 */
    private val TAG_ITEMS: Map<String, String> = mapOf(
        "forge:gems/amethyst" to "minecraft:amethyst_shard",
        "forge:ingots/copper" to "minecraft:copper_ingot",
        "forge:storage_blocks/copper" to "minecraft:copper_block",
        "forge:raw_materials/copper" to "minecraft:raw_copper",
        "forge:ingots/netherite" to "minecraft:netherite_ingot",
        "forge:storage_blocks/netherite" to "minecraft:netherite_block",
    )

    /** 用拆开的单词也拼不出来的注册名 */
    private val ALIASES: Map<String, Set<String>> = mapOf(
        // Unseen's Nether Backport
        "crying_obsidian" to setOf("cryobi"),
    )

    /** 任何一个都可以用来制作；没有对应物品也没有替代物品时为空 */
    internal fun forTag(tagId: String): List<ItemStack> {
        val item = TAG_ITEMS[tagId]?.let(::ResourceLocation)
        return item?.let(::sameItem).orEmpty()
            .ifEmpty { MaterialSubstituteConfigRead.stacks("#$tagId") }
            .ifEmpty { item?.let(::forMissingItem).orEmpty() }
    }

    /** 提示玩家缺少什么时用的名字：可以直接写进 MaterialSubstitutes */
    internal fun tagMaterial(tagId: String): String = TAG_ITEMS[tagId] ?: "#$tagId"

    /**
     * 1.12 没有这个名字的物品时，可以代替它的物品（元数据也要一致）。
     * 名字没变的物品返回空（按正常配方解析）；没有对应物品也没有替代物品时同样为空。
     */
    internal fun forMissingItem(itemId: ResourceLocation): List<ItemStack> = when {
        ModernItemNames.renamed(itemId) != null || !ForgeRegistries.ITEMS.containsKey(itemId) ->
            sameItem(itemId).ifEmpty { MaterialSubstituteConfigRead.stacks(itemId.toString()) }
        else -> emptyList()
    }

    /** 只能写一种物品的地方（战利品、进度图标）用的 [forMissingItem] */
    internal fun firstForMissingItem(itemId: ResourceLocation): ItemStack? = forMissingItem(itemId).firstOrNull()?.let { stack ->
        if (stack.metadata == OreDictionary.WILDCARD_VALUE) ItemStack(stack.item) else stack
    }

    /** 同一种物品：1.12 里改了名字的，或回移植模组加入的 */
    internal fun sameItem(itemId: ResourceLocation): List<ItemStack> {
        if (itemId.namespace != "minecraft") {
            return emptyList()
        }
        ModernItemNames.renamed(itemId)?.let { return listOf(it) }
        return if (ForgeRegistries.ITEMS.containsKey(itemId)) emptyList() else findBackports(itemId.path, ForgeRegistries.ITEMS).map(::ItemStack)
    }

    /** 回移植模组用自己的命名空间注册，写法可能是 crying_obsidian、cryingobsidian 或 block_copper；装了几个模组就可能有几个 */
    internal fun findBackports(path: String, items: Iterable<Item>): List<Item> {
        val words = path.split('_')
        val names = setOf(words.joinToString(""), words.reversed().joinToString("")) + ALIASES[path].orEmpty()
        return items.filter { item -> item.registryName?.path?.replace("_", "")?.lowercase() in names }
            .sortedBy { it.registryName.toString() }
    }
}
