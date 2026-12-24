package com.tacz.legacy.integration.aquaacrobatics

import com.fuzs.aquaacrobatics.config.ConfigHandler
import com.fuzs.aquaacrobatics.entity.player.IPlayerResizeable
import net.minecraft.entity.player.EntityPlayer

/**
 * 直接引用 Aqua Acrobatics 类的部分。只能在确认已安装该模组后调用（见 [AquaAcrobaticsCompat]）。
 */
internal object AquaAcrobaticsBridge {
    fun enableForcedCrawling() {
        ConfigHandler.MovementConfig.enableToggleCrawling = true
    }

    /** @return 是否成功设置（骑乘、飞行、爬梯时它不允许强制爬行） */
    fun setForcingCrawling(player: EntityPlayer, crawling: Boolean): Boolean {
        val resizeable = player as? IPlayerResizeable ?: return false
        if (crawling && !resizeable.canForceCrawling()) {
            return false
        }
        resizeable.setForcingCrawling(crawling)
        return resizeable.isForcingCrawling == crawling
    }

    fun isForcingCrawling(player: EntityPlayer): Boolean = (player as? IPlayerResizeable)?.isForcingCrawling ?: false
}
