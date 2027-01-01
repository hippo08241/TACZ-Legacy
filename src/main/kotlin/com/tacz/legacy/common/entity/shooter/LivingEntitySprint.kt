package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.resource.GunDataAccessor
import net.minecraft.entity.EntityLivingBase

/**
 * 冲刺状态处理，与上游 LivingEntityAim.tickSprint / LivingEntitySprint 一致：
 * 冲刺（且没有潜行）时 sprintTimeS 按真实时间增加到这把枪的 sprint_time，停止冲刺后按同样速度减到 0；
 * sprintTimeS > 0 时不能开火。瞄准或换弹（收尾阶段除外）时取消冲刺。
 */
public class LivingEntitySprint(
    private val shooter: EntityLivingBase,
    private val data: ShooterDataHolder,
) {
    public fun getProcessedSprintStatus(): Float {
        return data.sprintTimeS
    }

    /** 上游 getProcessedSprintStatus(sprint)：瞄准或换弹（收尾阶段除外）时不允许冲刺。 */
    public fun shouldBlockSprint(): Boolean {
        if (data.isAiming || data.tiltBlocksSprint) {
            return true
        }
        return data.reloadStateType.isReloading() && !data.reloadStateType.isReloadFinishing() && !Tweaks.gun { sprintWhileReloading }
    }

    public fun tickSprint() {
        if (shouldBlockSprint() && shooter.isSprinting) {
            shooter.isSprinting = false
        }
        val now = GunTime.nowMillis()
        if (data.sprintTimestamp == -1L) {
            data.sprintTimestamp = now
        }
        val stack = data.currentGunItem?.get() ?: return
        val iGun = stack.item as? IGun
        val gunData = iGun?.let { GunDataAccessor.getGunData(it.getGunId(stack)) }
        if (gunData == null) {
            data.sprintTimeS = 0f
        } else {
            val deltaS = (now - data.sprintTimestamp) / 1000f
            data.sprintTimeS = if (shooter.isSprinting && !shooter.isSneaking) {
                (data.sprintTimeS + deltaS).coerceAtMost(gunData.sprintTimeS.coerceAtLeast(0f))
            } else {
                (data.sprintTimeS - deltaS).coerceAtLeast(0f)
            }
        }
        data.sprintTimestamp = now
    }
}
