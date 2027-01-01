package com.tacz.legacy.addon.ammobox

import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.integration.OptionalIntegration
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack

/**
 * 附加内容：把弹药盒戴在饰品栏里（对应 1.20.1 的 Curios For Ammo Box）。1.12.2 没有 Curios，使用 Baubles 或它的分支 BaublesEX。
 *
 * 本体只通过这里读取戴着的弹药盒；没有安装 Baubles 或没有启用时总是空的。
 */
internal object AmmoBoxBaubles {
    private const val MOD_ID: String = "baubles"

    private val integration = OptionalIntegration(MOD_ID)

    private val enabled: Boolean
        get() = LegacyConfigManager.addons.ammoBoxBaubles.enabled

    fun preInit(): Unit = integration.run { BaublesBridge.preInit() }

    fun init(): Unit = integration.run { BaublesBridge.init() }

    /** 戴着的弹药盒。只读取，不要修改内容（见 [useWornBoxes]） */
    fun wornBoxes(player: EntityPlayer): List<ItemStack> =
        if (enabled) integration.call(emptyList()) { BaublesBridge.wornBoxes(player) } else emptyList()

    /** 依次处理戴着的弹药盒；[action] 可以改变里面的弹药，改变后会同步给客户端 */
    fun useWornBoxes(player: EntityPlayer, action: (ItemStack) -> Unit) {
        if (enabled) {
            integration.run { BaublesBridge.useWornBoxes(player, action) }
        }
    }
}
