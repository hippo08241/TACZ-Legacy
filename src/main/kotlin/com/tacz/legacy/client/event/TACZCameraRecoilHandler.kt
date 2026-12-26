package com.tacz.legacy.client.event

import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.client.gameplay.ClientAimingProgress
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.TACZGunPropertyResolver
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.item.ItemStack
import net.minecraftforge.client.event.EntityViewRenderEvent
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.apache.commons.math3.analysis.polynomials.PolynomialSplineFunction

@SideOnly(Side.CLIENT)
internal object TACZCameraRecoilHandler {
    private var pitchSplineFunction: PolynomialSplineFunction? = null
    private var yawSplineFunction: PolynomialSplineFunction? = null
    private var shootTimestamp: Long = -1L
    private var lastLoggedShootTimestamp: Long = -1L
    private var previousPitchOffset: Double = 0.0
    private var previousYawOffset: Double = 0.0

    @JvmStatic
    internal fun onLocalGunFire(player: EntityPlayerSP, stack: ItemStack) {
        val iGun = stack.item as? IGun ?: return
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(stack)) ?: return
        val operator = IGunOperator.fromLivingEntity(player)
        val recoil = TACZGunPropertyResolver.resolveCameraRecoil(
            stack = stack,
            iGun = iGun,
            gunData = gunData,
            aimingProgress = ClientAimingProgress.getLocal(),
            isCrawling = operator.getDataHolder().isCrawling,
        ) ?: return
        pitchSplineFunction = recoil.pitch
        yawSplineFunction = recoil.yaw
        shootTimestamp = GunTime.nowMillis()
        previousPitchOffset = 0.0
        previousYawOffset = 0.0
    }

    /**
     * 上游 CameraSetupEvent.applyCameraRecoil：按后坐力曲线直接改变玩家的视角（rotationPitch / rotationYaw），
     * 所以连射时准星会真的上抬，需要玩家自己往下压。每帧只加上曲线相对上一帧的增量。
     * 与上游一样只改当前角度、不改上一 tick 的角度，下一帧插值时自然过渡。
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    @JvmStatic
    internal fun onCameraSetup(event: EntityViewRenderEvent.CameraSetup) {
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: return
        if (event.entity != player) {
            return
        }
        val elapsed = GunTime.nowMillis() - shootTimestamp
        if (shootTimestamp < 0L || elapsed < 0L) {
            return
        }
        val elapsedMs = elapsed.toDouble()

        var appliedPitchDelta = 0.0
        pitchSplineFunction?.takeIf { it.isValidPoint(elapsedMs) }?.let { spline ->
            val value = spline.value(elapsedMs)
            appliedPitchDelta = value - previousPitchOffset
            player.rotationPitch = (player.rotationPitch - appliedPitchDelta.toFloat()).coerceIn(-90f, 90f)
            previousPitchOffset = value
        }

        var appliedYawDelta = 0.0
        yawSplineFunction?.takeIf { it.isValidPoint(elapsedMs) }?.let { spline ->
            val value = spline.value(elapsedMs)
            appliedYawDelta = value - previousYawOffset
            player.rotationYaw -= appliedYawDelta.toFloat()
            previousYawOffset = value
        }

        if (System.getProperty("tacz.focusedSmoke", "false").toBoolean()
            && lastLoggedShootTimestamp != shootTimestamp
            && (kotlin.math.abs(appliedPitchDelta) > 1.0E-4 || kotlin.math.abs(appliedYawDelta) > 1.0E-4)
        ) {
            lastLoggedShootTimestamp = shootTimestamp
            com.tacz.legacy.TACZLegacy.logger.info(
                "[FocusedSmoke] CAMERA_RECOIL_APPLIED shootTimestamp={} pitchDelta={} yawDelta={} playerPitch={}",
                shootTimestamp,
                "%.3f".format(appliedPitchDelta),
                "%.3f".format(appliedYawDelta),
                "%.3f".format(player.rotationPitch),
            )
        }
    }
}