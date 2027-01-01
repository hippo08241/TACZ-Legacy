package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.common.resource.GunPropertyCache

import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.attachment.AttachmentType
import net.minecraft.entity.EntityLivingBase

/**
 * 服务端瞄准逻辑。与上游 TACZ LivingEntityAim 行为一致。
 */
public class LivingEntityAim(
    private val shooter: EntityLivingBase,
    private val data: ShooterDataHolder,
    private val draw: LivingEntityDrawGun,
) {
    /**
     * 切换瞄准状态。
     */
    public fun aim(isAiming: Boolean) {
        val held = data.heldGun() ?: return
        // 与上游一致：切枪、拉栓中也可以瞄准，只有枪械数据要求时才在换弹/拉栓中禁止瞄准
        if (isAiming && shouldBlockAim(held.gunData)) {
            data.isAiming = false
            return
        }
        data.isAiming = isAiming
    }

    private fun shouldBlockAim(gunData: com.tacz.legacy.common.resource.GunCombatData): Boolean {
        return (gunData.forceAimExitOnReload && data.reloadStateType.isReloading()) ||
            (gunData.forceAimExitOnBolt && data.isBolting)
    }

    /**
     * 切换已安装瞄具的倍率（与上游 LivingEntityAim.zoom 一致）：倍率序号 +1，
     * 实际倍率按瞄具 display 的 zoom 列表循环取值。枪械自带（内置）瞄具不可切换。
     */
    public fun zoom() {
        val held = data.heldGun() ?: return
        val scope = held.iGun.getAttachment(held.stack, AttachmentType.SCOPE)
        val iAttachment = scope.item as? IAttachment ?: return
        // 避免上溢变成负数
        val next = (iAttachment.getZoomNumber(scope) + 1) % (Int.MAX_VALUE - 1)
        iAttachment.setZoomNumber(scope, next)
        held.iGun.installAttachment(held.stack, scope)
    }

    /**
     * 每 tick 更新瞄准进度（0.0 ~ 1.0）。
     */
    public fun tickAimingProgress() {
        // 上一 tick 的进度，供客户端在两个 tick 之间插值（上游 LocalPlayerDataHolder.oldAimingProgress）
        data.prevAimingProgress = data.aimingProgress
        val held = data.heldGun()
        if (held == null) {
            data.aimingProgress = 0f
            data.prevAimingProgress = 0f
            return
        }
        // 上游客户端每 tick 检查：换弹/拉栓中且枪械要求退出瞄准时取消瞄准
        if (data.isAiming && shouldBlockAim(held.gunData)) {
            data.isAiming = false
        }
        // 已经到头时不需要开镜时间；生物和不瞄准的玩家绝大多数时间都在这里返回
        if (if (data.isAiming) data.aimingProgress >= 1f else data.aimingProgress <= 0f) {
            return
        }

        // 开镜时间经配件修正（上游 AdsModifier）
        val aimTimeS = GunPropertyCache.of(held.stack, held.iGun, held.gunId, held.gunData)?.aimTimeS ?: held.gunData.aimTimeS
        val aimTimeMs = (aimTimeS.coerceAtLeast(0f) * 1000).toLong()
        if (aimTimeMs <= 0) {
            data.aimingProgress = if (data.isAiming) 1f else 0f
            return
        }

        val tickDeltaMs = 50L // 50ms per tick
        val progressPerTick = tickDeltaMs.toFloat() / aimTimeMs
        if (data.isAiming) {
            data.aimingProgress = (data.aimingProgress + progressPerTick).coerceIn(0f, 1f)
        } else {
            data.aimingProgress = (data.aimingProgress - progressPerTick).coerceIn(0f, 1f)
        }
    }
}
