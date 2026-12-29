package com.tacz.legacy.common.config

import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation

/** 能放进展示柜和洞洞板的物品（上游 GunPegboardItemConfigRead）：黑名单优先，其次白名单，默认是枪械、配件、弹药和弹药盒 */
internal object GunPegboardItemConfigRead {
    @Volatile
    private var whitelist: Set<ResourceLocation> = emptySet()

    @Volatile
    private var blacklist: Set<ResourceLocation> = emptySet()

    internal fun reload(whitelistItems: List<String>, blacklistItems: List<String>) {
        whitelist = parse(whitelistItems)
        blacklist = parse(blacklistItems)
    }

    internal fun canPlace(stack: ItemStack): Boolean {
        val item = stack.item
        val id = item.registryName
        return when {
            stack.isEmpty || id in blacklist -> false
            id in whitelist -> true
            else -> item is IGun || item is IAttachment || item is IAmmo || item is IAmmoBox
        }
    }

    private fun parse(ids: List<String>): Set<ResourceLocation> =
        ids.map(String::trim).filter(String::isNotEmpty).mapTo(LinkedHashSet()) { ResourceLocation(it) }
}
