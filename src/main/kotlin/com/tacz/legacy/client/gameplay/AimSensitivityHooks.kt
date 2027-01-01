package com.tacz.legacy.client.gameplay

import com.tacz.legacy.addon.scope.client.ScopePip
import com.tacz.legacy.addon.tweaks.client.TweaksClient
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/**
 * 持枪时的鼠标视角输入修正（上游 MouseHandlerMixin#reduceSensitivity）：
 * 开镜时按瞄具倍率与屏幕距离系数（MDV）降低灵敏度，趴下时限制俯仰角。
 *
 * EntityRenderer#updateCameraAndRender 把鼠标位移交给 EntityPlayerSP#turn(yaw, pitch)，
 * 这里修改它的两个参数。注意 1.12 的 Entity#turn 是 rotationPitch -= pitch * 0.15，与 1.20 的符号相反。
 */
public object AimSensitivityHooks {
    /** Entity#turn 中鼠标输入到角度的比例 */
    private const val TURN_SCALE: Double = 0.15

    @JvmStatic
    public fun modifyYaw(player: EntityPlayerSP, yaw: Float): Float {
        val multiplier = resolveMultiplier(player) ?: return yaw
        return (yaw * multiplier).toFloat()
    }

    @JvmStatic
    public fun modifyPitch(player: EntityPlayerSP, pitch: Float): Float {
        val multiplier = resolveMultiplier(player) ?: return pitch
        val scaled = pitch * multiplier
        if (!IGunOperator.fromLivingEntity(player).getDataHolder().isCrawling || player.isInWater) {
            return scaled.toFloat()
        }
        val server = LegacyConfigManager.server
        return clampCrawlPitchInput(scaled, player.rotationPitch.toDouble(), TweaksClient.crawlMaxUpAngle(player, server.crawlMaxUpAngle), server.crawlMaxDownAngle).toFloat()
    }

    /** 不持枪时返回 null（不修改） */
    private fun resolveMultiplier(player: EntityPlayerSP): Double? {
        val stack = player.heldItemMainhand
        val iGun = IGun.getIGunOrNull(stack) ?: return null
        val zoom = ScopePip.aimingZoom(stack, iGun.getAimingZoom(stack))
        val progress = IGunOperator.fromLivingEntity(player).getSynAimingProgress()
        val client = LegacyConfigManager.client
        return sensitivityMultiplier(
            zoom = zoom.toDouble(),
            aimingProgress = progress.toDouble(),
            originalFov = Minecraft.getMinecraft().gameSettings.fovSetting.toDouble(),
            baseMultiplier = client.zoomSensitivityBaseMultiplier,
            screenDistanceCoefficient = client.screenDistanceCoefficient,
        ) * TweaksClient.sensitivity(progress)
    }

    /**
     * 上游公式：sens = 1 + (base - 1) * progress，
     * 当前 fov = magnificationToFov(1 + (zoom - 1) * easeInExpo(progress), fov)，
     * 结果 = zoomSensitivityRatio(当前 fov, fov, 系数) * sens。
     */
    internal fun sensitivityMultiplier(
        zoom: Double,
        aimingProgress: Double,
        originalFov: Double,
        baseMultiplier: Double,
        screenDistanceCoefficient: Double,
    ): Double {
        val progress = aimingProgress.coerceIn(0.0, 1.0)
        val fovProgress = easeInExpo(progress)
        val sensitivity = 1 + (baseMultiplier - 1) * progress
        val currentFov = magnificationToFov(1 + (zoom - 1) * fovProgress, originalFov)
        return zoomSensitivityRatio(currentFov, originalFov, screenDistanceCoefficient) * sensitivity
    }

    /**
     * 趴下时把俯仰输入限制在 [-maxUp, maxDown] 度内（上游 getCrawlPitch）。
     * 已经超出范围时只允许往范围内转。1.12 中向下看是减去负的输入，所以上下界与上游互换。
     */
    internal fun clampCrawlPitchInput(input: Double, currentPitch: Double, maxUpAngle: Double, maxDownAngle: Double): Double {
        val minPitch = -maxUpAngle
        val maxPitch = maxDownAngle
        // newPitch = currentPitch - input * 0.15
        val lower = min(0.0, (currentPitch - maxPitch) / TURN_SCALE)
        val upper = max(0.0, (currentPitch - minPitch) / TURN_SCALE)
        return input.coerceIn(lower, upper)
    }

    internal fun easeInExpo(x: Double): Double = when {
        x <= 0.0 -> 0.0
        x >= 1.0 -> 1.0
        else -> 2.0.pow(10 * x - 10)
    }

    internal fun magnificationToFov(magnification: Double, currentFov: Double): Double {
        val currentTan = tan(Math.toRadians(currentFov / 2))
        return Math.toDegrees(atan(currentTan / magnification)) * 2
    }

    internal fun zoomSensitivityRatio(currentFov: Double, originFov: Double, coefficient: Double): Double {
        return atan(tan(Math.toRadians(currentFov / 2)) * coefficient) /
            atan(tan(Math.toRadians(originFov / 2)) * coefficient)
    }
}
