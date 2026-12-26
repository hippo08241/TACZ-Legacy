package com.tacz.legacy.client.gameplay

import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack

/**
 * 背包直读枪械的客户端可用弹药数（上游 ClientAmmoCount）。
 * 显示与状态机每帧都会读，共用 50 ms 的缓存。
 */
public object ClientAmmoCount {
    public const val MAX_DISPLAY_COUNT: Int = 9999
    private const val CACHE_MILLIS: Long = 50L

    private var cachedGun: ItemStack? = null
    private var cachedAtMs: Long = -1L
    private var cachedCount: Int = 0

    @JvmStatic
    public fun get(player: EntityPlayer, gun: ItemStack): Int {
        if (!IGunOperator.fromLivingEntity(player).needCheckAmmo()) {
            return MAX_DISPLAY_COUNT
        }
        return LegacyRuntimeTooltipSupport.countInventoryAmmo(player, gun).coerceIn(0, MAX_DISPLAY_COUNT)
    }

    @JvmStatic
    public fun getCached(player: EntityPlayer, gun: ItemStack): Int {
        val now = GunTime.nowMillis()
        val elapsed = now - cachedAtMs
        if (gun !== cachedGun || cachedAtMs < 0L || elapsed < 0L || elapsed >= CACHE_MILLIS) {
            cachedCount = get(player, gun)
            cachedGun = gun
            cachedAtMs = now
        }
        return cachedCount
    }

    @JvmStatic
    public fun isInventoryFed(gun: ItemStack): Boolean = (gun.item as? IGun)?.useInventoryAmmo(gun) == true
}
