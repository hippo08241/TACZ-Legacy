package com.tacz.legacy.client.renderer.other

import com.tacz.legacy.api.event.EntityHurtByGunEvent
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.common.resource.GunDataAccessor
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.entity.EntityLivingBase
import net.minecraft.util.math.MathHelper
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side

/**
 * 被子弹击中时的受伤晃动（上游 GunHurtBobTweak + PlayerHurtByGunEvent）：
 * 本地玩家被枪击中后 500 ms 内，用开枪那把枪的 hurt_bob_tweak_multiplier 代替原版受伤晃动。
 */
public object GunHurtBobTweak {
    /** 原版受伤晃动持续 500 ms，超过说明不是这次子弹造成的伤害 */
    private const val HURT_WINDOW_MS: Long = 500L
    private const val DEFAULT_MULTIPLIER: Float = 0.05f

    @Volatile private var hurtByGunTimestamp: Long = -1L
    @Volatile private var lastTweakMultiplier: Float = DEFAULT_MULTIPLIER

    @SubscribeEvent
    @JvmStatic
    public fun onPlayerHurtByGun(event: EntityHurtByGunEvent.Post) {
        if (event.logicalSide != Side.CLIENT) return
        val player = Minecraft.getMinecraft().player ?: return
        if (event.hurtEntity !== player) return
        val gunData = GunDataAccessor.getGunData(event.gunId) ?: return
        markTimestamp(gunData.hurtBobTweakMultiplier)
    }

    @JvmStatic
    public fun markTimestamp(multiplier: Float) {
        hurtByGunTimestamp = GunTime.nowMillis()
        lastTweakMultiplier = multiplier
    }

    @JvmStatic
    public fun resetTimestamp() {
        hurtByGunTimestamp = -1L
        lastTweakMultiplier = DEFAULT_MULTIPLIER
    }

    /**
     * 在 EntityRenderer#hurtCameraEffect 开头调用。
     * @return true 表示已经按枪械倍率处理，取消原版受伤晃动
     */
    @JvmStatic
    public fun apply(entity: EntityLivingBase, partialTicks: Float): Boolean {
        if (!GunTime.isWithin(hurtByGunTimestamp, HURT_WINDOW_MS)) {
            return false
        }
        var zRot = entity.hurtTime.toFloat() - partialTicks
        if (zRot < 0f) {
            return true
        }
        zRot /= entity.maxHurtTime.toFloat().coerceAtLeast(1f)
        zRot = MathHelper.sin(zRot * zRot * zRot * zRot * Math.PI.toFloat())
        val multiplier = lastTweakMultiplier
        val yRot = entity.attackedAtYaw * multiplier
        zRot *= multiplier
        // 与上游一致：绕 X 轴（俯仰）而不是原版的 Z 轴倾斜
        GlStateManager.rotate(-yRot, 0f, 1f, 0f)
        GlStateManager.rotate(-zRot * 14.0f, 1f, 0f, 0f)
        GlStateManager.rotate(yRot, 0f, 1f, 0f)
        return true
    }
}
