package com.tacz.legacy.client.resource

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.client.Minecraft
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.network.FMLNetworkEvent

/**
 * 客户端：应用/撤销远程服务器同步来的枪包逻辑数据。只在客户端主线程调用。
 */
internal object TACZClientPackSync {
    fun apply(remote: TACZRuntimeSnapshot, payloadBytes: Int): Unit {
        val local = TACZGunPackRuntimeRegistry.getLocalSnapshot()
        val applied = TACZGunPackRuntimeRegistry.applyRemoteData(remote)
        TACZClientAssetManager.refreshRuntimeData(applied)

        val changedGuns = remote.guns.count { (id, gun) -> local.guns[id]?.data?.raw != gun.data.raw }
        val missingDisplays = remote.guns.values.count { gun -> gun.index.display?.let { it !in applied.gunDisplays } ?: false }
        TACZLegacy.logger.info(
            "[GunPackSync] Applied gun pack data from the server ({} bytes): {} gun(s), {} attachment(s), {} ammo, {} recipe(s); {} gun data differ from local packs, {} gun(s) have no local display.",
            payloadBytes,
            remote.guns.size,
            remote.attachments.size,
            remote.ammos.size,
            remote.recipes.size,
            changedGuns,
            missingDisplays,
        )
        remote.issues.forEach { issue -> TACZLegacy.logger.warn("[GunPackSync] {}", issue) }
    }

    @SubscribeEvent
    fun onDisconnect(event: FMLNetworkEvent.ClientDisconnectionFromServerEvent): Unit {
        // 该事件在网络线程触发
        val mc = Minecraft.getMinecraft()
        mc.addScheduledTask {
            if (TACZGunPackRuntimeRegistry.clearRemoteData()) {
                TACZClientAssetManager.refreshRuntimeData(TACZGunPackRuntimeRegistry.getSnapshot())
                TACZLegacy.logger.info("[GunPackSync] Restored local gun pack data after leaving the server.")
            }
        }
    }
}
