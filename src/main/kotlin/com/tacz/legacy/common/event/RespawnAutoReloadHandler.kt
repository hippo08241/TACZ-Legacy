package com.tacz.legacy.common.event

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.entity.shooter.TACZGunScriptAPI
import com.tacz.legacy.common.resource.GunDataAccessor
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.PlayerEvent

/**
 * AutoReloadWhenRespawn：重生后给背包里的枪装满子弹（上游 PlayerRespawnEvent）。
 * 背包直读的枪跳过；燃料枪消耗 1 个燃料装满；创造模式不消耗备弹。
 */
internal object RespawnAutoReloadHandler {
    @SubscribeEvent
    fun onPlayerRespawn(event: PlayerEvent.PlayerRespawnEvent) {
        if (!LegacyConfigManager.common.autoReloadWhenRespawn) {
            return
        }
        val player = event.player
        if (player.world.isRemote) {
            return
        }
        val dataHolder = IGunOperator.fromLivingEntity(player).getDataHolder()
        for (stack in player.inventory.mainInventory) {
            val iGun = stack.item as? IGun ?: continue
            val gunData = GunDataAccessor.getGunData(iGun.getGunId(stack)) ?: continue
            val feedType = gunData.reloadType.lowercase()
            if (feedType == "inventory") {
                continue
            }
            val isFuel = feedType == "fuel"
            val api = TACZGunScriptAPI.create(player, dataHolder, stack)
            val needAmmoCount = api.getNeededAmmoAmount()
            if (player.isCreative) {
                api.putAmmoInMagazine(needAmmoCount)
            } else {
                val consumed = api.consumeAmmoFromPlayer(if (isFuel) 1 else needAmmoCount)
                api.putAmmoInMagazine(if (isFuel) needAmmoCount * consumed else consumed)
            }
        }
    }
}
