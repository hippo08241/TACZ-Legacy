package com.tacz.legacy.common.event

import com.tacz.legacy.api.entity.KnockBackModifier
import net.minecraftforge.event.entity.living.LivingKnockBackEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/**
 * 子弹命中时用子弹自身的击退强度替换原版受伤击退（上游 KnockbackChange）。
 * 子弹在造成伤害前设置强度、结束后复原；强度为 0 时取消击退
 * （1.12 的 knockBack 即使强度为 0 也会把速度减半，上游 1.20 在强度为 0 时什么都不做）。
 */
internal object BulletKnockbackHandler {
    @SubscribeEvent
    fun onKnockback(event: LivingKnockBackEvent) {
        val modifier = event.entityLiving as? KnockBackModifier ?: return
        when (val strength = replacementStrength(modifier.getKnockBackStrength())) {
            null -> Unit
            0.0f -> event.isCanceled = true
            else -> event.strength = strength
        }
    }

    /** @return null 表示不修改（没有子弹在结算），0 表示取消击退，其余为替换后的强度 */
    internal fun replacementStrength(modifierStrength: Double): Float? = when {
        modifierStrength < 0.0 -> null
        modifierStrength == 0.0 -> 0.0f
        else -> modifierStrength.toFloat()
    }
}
