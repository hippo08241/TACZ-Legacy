package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.GunPropertyCache
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.SharedMonsterAttributes
import net.minecraft.entity.ai.attributes.AttributeModifier
import java.util.UUID

/**
 * 持枪时的移动速度修正，与上游 LivingEntitySpeedModifier 一致（仅服务端，属性会同步给客户端）：
 * - 重量：-WeightSpeedMultiplier × 枪重（含配件），按基础值相乘（1.12 operation 1 = MULTIPLY_BASE）
 * - movement_speed：换弹 / 瞄准 / 平时三种系数，按总值相乘（1.12 operation 2 = MULTIPLY_TOTAL）
 * 不持枪时两项都移除。
 */
internal object LivingEntitySpeedModifier {
    private val EXTRA_SPEED_MODIFIER_UUID: UUID = UUID.fromString("4D5696AE-A7C5-C59C-80E9-2A2DC8373C46")
    private val WEIGHT_SPEED_MODIFIER_UUID: UUID = UUID.fromString("2CB6F5AD-C6D2-9D29-4E84-0856ACD47CDB")
    private const val OPERATION_MULTIPLY_BASE: Int = 1
    private const val OPERATION_MULTIPLY_TOTAL: Int = 2

    fun update(shooter: EntityLivingBase, data: ShooterDataHolder) {
        if (shooter.world.isRemote || !shooter.isEntityAlive) {
            return
        }
        val attribute = shooter.getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED) ?: return
        val stack = shooter.heldItemMainhand
        val props = (stack.item as? IGun)?.let { GunPropertyCache.of(stack) }
        if (props == null) {
            if (stack.item !is IGun) {
                attribute.removeModifier(WEIGHT_SPEED_MODIFIER_UUID)
                attribute.removeModifier(EXTRA_SPEED_MODIFIER_UUID)
            }
            return
        }
        val weightFactor = LegacyConfigManager.server.weightSpeedMultiplier
        if (weightFactor > 0) {
            apply(attribute, WEIGHT_SPEED_MODIFIER_UUID, "Gun Speed Modifier", props.weight * -weightFactor, OPERATION_MULTIPLY_BASE)
        }
        val speed = props.moveSpeed
        val target = when {
            data.reloadStateType.isReloading() -> speed.reload
            data.isAiming -> speed.aim
            else -> speed.base
        }
        apply(attribute, EXTRA_SPEED_MODIFIER_UUID, "Extra Gun Speed Modifier", target.toDouble(), OPERATION_MULTIPLY_TOTAL)
    }

    private fun apply(
        attribute: net.minecraft.entity.ai.attributes.IAttributeInstance,
        uuid: UUID,
        name: String,
        amount: Double,
        operation: Int,
    ) {
        val current = attribute.getModifier(uuid)
        if (current != null && current.amount == amount) {
            return
        }
        attribute.removeModifier(uuid)
        attribute.applyModifier(AttributeModifier(uuid, name, amount, operation).setSaved(false))
    }
}
