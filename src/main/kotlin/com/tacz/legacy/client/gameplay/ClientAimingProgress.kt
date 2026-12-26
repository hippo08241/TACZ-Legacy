package com.tacz.legacy.client.gameplay

import com.tacz.legacy.api.entity.IGunOperator
import net.minecraft.client.Minecraft
import net.minecraft.entity.EntityLivingBase

/**
 * 两个 tick 之间插值的瞄准进度（上游 IClientPlayerGunOperator.getClientAimingProgress）。
 * 渲染、相机后坐力、动画都应读这个值，否则 20 Hz 的 tick 进度在高帧率下会一跳一跳。
 */
public object ClientAimingProgress {
    @JvmStatic
    public fun get(entity: EntityLivingBase, partialTicks: Float): Float {
        val holder = IGunOperator.fromLivingEntity(entity).getDataHolder()
        val prev = holder.prevAimingProgress
        val current = IGunOperator.fromLivingEntity(entity).getSynAimingProgress()
        return lerp(prev, current, partialTicks)
    }

    /** 本地玩家当前帧的插值瞄准进度 */
    @JvmStatic
    public fun getLocal(): Float {
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: return 0f
        return get(player, mc.renderPartialTicks)
    }

    /** 开镜时摄像机动画的减弱倍率（上游 GunItemRendererWrapper）：1 - 进度 + 进度 / √倍率 */
    @JvmStatic
    public fun cameraAnimationMultiplier(aimingProgress: Float, zoom: Float): Float =
        1f - aimingProgress + aimingProgress / Math.sqrt(zoom.coerceAtLeast(1f).toDouble()).toFloat()

    internal fun lerp(prev: Float, current: Float, partialTicks: Float): Float =
        prev + (current - prev) * partialTicks.coerceIn(0f, 1f)
}
