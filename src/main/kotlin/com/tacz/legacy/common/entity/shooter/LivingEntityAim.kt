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
        if (data.heldGun() == null) return

        // 切枪中不允许瞄准
        if (draw.getDrawCoolDown() != 0L) return
        // 在拉栓中不允许瞄准
        if (data.isBolting) return

        data.isAiming = isAiming
        data.aimingTimestamp = System.currentTimeMillis()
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
        val held = data.heldGun()
        if (held == null) {
            data.aimingProgress = 0f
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
