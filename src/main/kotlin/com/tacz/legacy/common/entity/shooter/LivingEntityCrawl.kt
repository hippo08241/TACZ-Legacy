package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.integration.aquaacrobatics.AquaAcrobaticsCompat
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer

/**
 * 趴下（与上游 LivingEntityCrawl 一致）。1.12.2 没有趴下姿势，姿势本身交给 Aqua Acrobatics 的强制爬行，
 * 这里只负责判断能否趴下，并维护 [ShooterDataHolder.isCrawling]（趴下时的后坐力倍率、动画状态机都读它）。
 * 只有玩家能趴下；未安装 Aqua Acrobatics 时不会进入趴下状态。
 */
public class LivingEntityCrawl(
    private val shooter: EntityLivingBase,
    private val data: ShooterDataHolder,
) {
    public fun crawl(isCrawl: Boolean) {
        setCrawling(isCrawl && canCrawl())
    }

    /** 每 tick：姿势被别的原因改掉（站起来、下水、上梯子）或不再满足趴下条件时退出趴下 */
    public fun tickCrawling() {
        val player = shooter as? EntityPlayer ?: return
        if (isTurnedOff()) {
            // 只放弃自己的状态，趴下的姿势交给其他模组
            data.isCrawling = false
            return
        }
        if (shooter.world.isRemote) {
            // 客户端只同步状态：强制爬行由服务端设置并经数据同步传来
            data.isCrawling = AquaAcrobaticsCompat.isCrawling(player)
            return
        }
        if (!data.isCrawling) {
            return
        }
        if (!AquaAcrobaticsCompat.isCrawling(player) || !canCrawl()) {
            setCrawling(false)
        }
    }

    private fun isTurnedOff(): Boolean = Tweaks.isOn { !crawl.enabled }

    private fun canCrawl(): Boolean {
        val player = shooter as? EntityPlayer ?: return false
        if (isTurnedOff()) {
            return false
        }
        if (!LegacyConfigManager.server.enableCrawl || !AquaAcrobaticsCompat.isLoaded) {
            return false
        }
        if (!player.isEntityAlive || player.isSpectator || player.isRiding || player.isPlayerSleeping ||
            player.isElytraFlying || player.isInWater || player.capabilities.isFlying || player.isOnLadder ||
            !player.onGround && !data.isCrawling
        ) {
            return false
        }
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: return LegacyConfigManager.server.enableCrawlWithoutGun
        return GunDataAccessor.getGunData(iGun.getGunId(stack))?.canCrawl ?: false
    }

    private fun setCrawling(crawling: Boolean) {
        val player = shooter as? EntityPlayer ?: return
        if (data.isCrawling == crawling) {
            return
        }
        val applied = AquaAcrobaticsCompat.setCrawling(player, crawling)
        data.isCrawling = crawling && applied
    }
}
