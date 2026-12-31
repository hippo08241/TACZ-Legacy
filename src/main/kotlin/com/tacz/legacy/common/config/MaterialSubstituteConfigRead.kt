package com.tacz.legacy.common.config

import com.tacz.legacy.TACZLegacy
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.registry.ForgeRegistries
import net.minecraftforge.oredict.OreDictionary

/**
 * 服务端设置 MaterialSubstitutes：游戏里没有的配方材料用什么代替。
 *
 * 每行写“材料=替代物品”，替代物品可以用逗号写多个，任何一个都能用来制作。
 * 材料写新版本的物品名（minecraft:copper_ingot）或 #标签（#forge:plates/steel）；
 * 替代物品写 1.12 的物品名，可以带 @元数据（@* 表示全部），或 ore:矿物词典名。
 */
internal object MaterialSubstituteConfigRead {
    private val ITEM = Regex("[a-z0-9_.-]+:[a-z0-9_./-]+(@(\\d+|\\*))?")
    private val KEY = Regex("#?[a-z0-9_.-]+:[a-z0-9_./-]+")
    private const val ORE_PREFIX: String = "ore:"

    @Volatile
    private var substitutes: Map<String, List<String>> = parse(ServerConfigValues().materialSubstitutes)

    /** 内容每改变一次就加一；保存着解析结果的地方用它判断是否过期 */
    @Volatile
    internal var revision: Int = 0
        private set

    /** 内容改变后调用（客户端用来刷新配方查看模组） */
    internal var onChanged: (() -> Unit)? = null

    internal fun reload(lines: List<String>) {
        val parsed = parse(lines)
        if (parsed == substitutes) {
            return
        }
        substitutes = parsed
        revision++
        onChanged?.invoke()
    }

    /** [material] 是物品名，或带 # 的标签；没有设置，或设置的物品都不存在时为空 */
    internal fun stacks(material: String): List<ItemStack> = substitutes[material].orEmpty().flatMap(::resolve)

    /** 写了替代物品、但那些物品在游戏里一个都没有的材料 */
    internal fun unresolved(): Map<String, List<String>> = substitutes.filterValues { values -> values.all { resolve(it).isEmpty() } }

    private fun parse(lines: List<String>): Map<String, List<String>> {
        val result = LinkedHashMap<String, List<String>>()
        lines.map(String::trim).filter(String::isNotEmpty).forEach { line ->
            val key = line.substringBefore('=').trim().lowercase()
            val values = line.substringAfter('=', "").split(',').map(String::trim).filter(String::isNotEmpty)
            if (!KEY.matches(key) || values.isEmpty() || values.any { !it.startsWith(ORE_PREFIX) && !ITEM.matches(it.lowercase()) }) {
                TACZLegacy.logger.warn("Ignored MaterialSubstitutes entry '{}': expected material=item, for example minecraft:copper_ingot=minecraft:redstone_block", line)
                return@forEach
            }
            result[key] = (result[key].orEmpty() + values).distinct()
        }
        return result
    }

    private fun resolve(value: String): List<ItemStack> {
        if (value.startsWith(ORE_PREFIX)) {
            return OreDictionary.getOres(value.removePrefix(ORE_PREFIX), false).map(ItemStack::copy)
        }
        val id = ResourceLocation(value.substringBefore('@').lowercase())
        val item: Item = ForgeRegistries.ITEMS.takeIf { it.containsKey(id) }?.getValue(id) ?: return emptyList()
        val meta = value.substringAfter('@', "0")
        return listOf(ItemStack(item, 1, if (meta == "*") OreDictionary.WILDCARD_VALUE else meta.toIntOrNull() ?: 0))
    }
}
