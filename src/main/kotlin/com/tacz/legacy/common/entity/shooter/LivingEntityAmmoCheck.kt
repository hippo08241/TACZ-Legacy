package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.addon.mobgun.MobGuns
import com.tacz.legacy.addon.npc.EntityGunnerNpc
import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer

/**
 * 弹药存量检查辅助，与上游 TACZ LivingEntityAmmoCheck 一致：
 * - [needCheckAmmo]：是否需要检查/消耗背包里的备弹。只有创造模式玩家不需要。
 * - [consumesAmmoOrNot]：射击时是否扣弹匣里的子弹。创造模式玩家由 CreativePlayerConsumeAmmo 决定（默认扣）。
 *
 * 无限备弹（reload.infinite）只影响换弹是否消耗备弹，由换弹逻辑自己判断（isReloadingNeedConsumeAmmo），不在这里处理。
 */
public class LivingEntityAmmoCheck(
    private val shooter: EntityLivingBase,
    @Suppress("unused") private val data: ShooterDataHolder,
) {
    public fun needCheckAmmo(): Boolean {
        if (shooter is EntityPlayer) {
            return !shooter.isCreative
        }
        // NPC 没有背包，弹药无限（上游 AutoGunOperator）；普通生物由设置决定
        return shooter !is EntityGunnerNpc && !MobGuns.hasEndlessAmmo(shooter)
    }

    public fun consumesAmmoOrNot(): Boolean {
        if (shooter is EntityPlayer) {
            return (!shooter.isCreative || LegacyConfigManager.common.creativePlayerConsumeAmmo) && !Tweaks.shootsForFree(shooter)
        }
        return true
    }
}
