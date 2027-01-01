package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.addon.tweaks.bullet.BulletInteractions
import com.tacz.legacy.common.entity.MultiPartTargets
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.common.foundation.TaczDebugState
import com.tacz.legacy.api.event.GunMeleeEvent
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageMelee
import com.tacz.legacy.common.resource.GunCombatData
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.GunMeleeCombatData
import com.tacz.legacy.common.resource.MeleeEffectData
import net.minecraft.enchantment.EnchantmentHelper
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.SharedMonsterAttributes
import net.minecraft.entity.ai.attributes.AttributeModifier
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.item.ItemStack
import net.minecraft.potion.PotionEffect
import net.minecraft.util.DamageSource
import net.minecraft.util.EnumParticleTypes
import net.minecraft.util.math.Vec3d
import net.minecraft.world.WorldServer
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.registry.ForgeRegistries
import net.minecraftforge.fml.relauncher.Side
import java.util.UUID

/**
 * 近战逻辑。与上游 TACZ LivingEntityMelee / ModernKineticGunItem.melee 行为一致：
 * 枪口（刺刀）> 枪托 > 枪械默认近战数据，距离与冷却都要加上枪械本身的值。
 * 客户端只记录冷却时间（预测），伤害只在服务端结算。
 */
public class LivingEntityMelee(
    private val shooter: EntityLivingBase,
    private val data: ShooterDataHolder,
    private val draw: LivingEntityDrawGun,
) {
    /** 实际生效的近战参数（刺刀 / 枪托 / 默认三选一） */
    internal class MeleeSource(
        val prepTime: Float,
        val cooldown: Float,
        val damage: Float,
        val distance: Float,
        val rangeAngle: Float,
        val knockback: Float,
        val effects: List<MeleeEffectData>,
    )

    /**
     * 发起近战攻击。
     */
    public fun melee() {
        val held = data.heldGun() ?: return
        val currentGunItem = held.stack
        // 服务端与射击相同，给出 SYNC_GRACE_MS 的宽限：客户端按本地计时判定冷却结束后发出请求
        val grace = if (shooter.world.isRemote) 0L else LivingEntityShoot.SYNC_GRACE_MS
        // 切枪中
        if (draw.getDrawCoolDown() > grace) return
        // 拉栓中
        if (data.isBolting) return
        // 近战冷却中
        if (getMeleeCoolDown() > grace) return

        val side = if (shooter.world.isRemote) Side.CLIENT else Side.SERVER
        if (MinecraftForge.EVENT_BUS.post(GunMeleeEvent(shooter, currentGunItem, side))) return

        data.meleeTimestamp = GunTime.nowMillis()
        if (shooter.world.isRemote) return

        TACZNetworkHandler.sendToTrackingEntity(ServerMessageMelee(shooter.entityId, currentGunItem), shooter)
        val source = resolveSource(held.iGun, currentGunItem, held.gunData)
        // 前摇按 tick 计数：prep × 20，计数归零后的下一 tick 结算伤害
        data.meleePrepTickCount = if (source != null) maxOf(0, (source.prepTime * 20).toInt()) else -1
    }

    /**
     * 每 tick 推进近战前摇（上游 scheduleTickMelee）。
     */
    public fun tickMelee() {
        if (data.meleePrepTickCount > 0) {
            data.meleePrepTickCount--
            return
        }
        if (data.meleePrepTickCount == 0) {
            data.meleePrepTickCount = -1
            if (shooter.world.isRemote) return
            val held = data.heldGun() ?: return
            val source = resolveSource(held.iGun, held.stack, held.gunData) ?: return
            val gunMelee = held.gunData.meleeData ?: GunMeleeCombatData.DEFAULT
            doMelee(gunMelee.distance, source)
        }
    }

    public fun getMeleeCoolDown(): Long {
        val currentGunItem = data.currentGunItem?.get() ?: return 0
        val iGun = currentGunItem.item as? IGun ?: return 0
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(currentGunItem)) ?: return -1
        val gunMelee = gunData.meleeData ?: GunMeleeCombatData.DEFAULT
        val extra = resolveSource(iGun, currentGunItem, gunData)?.cooldown ?: 0f
        val total = gunMelee.cooldown + extra
        // 给 5 ms 的窗口时间，以平衡延迟
        val coolDown = (total * 1000).toLong() - (GunTime.nowMillis() - data.meleeTimestamp) - 5
        return if (coolDown < 0) 0 else coolDown
    }

    private fun doMelee(gunDistance: Float, source: MeleeSource) {
        // 枪长 + 刺刀长 = 总长
        val distance = (gunDistance + source.distance).toDouble()
        val look = Vec3d.fromPitchYaw(shooter.rotationPitch, shooter.rotationYaw)
        val eyePos = Vec3d(shooter.posX, shooter.posY + shooter.eyeHeight, shooter.posZ)
        val candidates = shooter.world.getEntitiesWithinAABB(
            EntityLivingBase::class.java, shooter.entityBoundingBox.grow(distance),
        )
        val realDamage by lazy(LazyThreadSafetyMode.NONE) { resolveDamage(source.damage) }
        var hitAny = false
        // 一节一节连成的生物只打中最近的一节
        val struck = HashSet<Int>()
        for (living in candidates.sortedBy(shooter::getDistanceSq)) {
            val targetEye = Vec3d(living.posX, living.posY + living.eyeHeight, living.posZ)
            if (isInMeleeCone(eyePos, look, distance, targetEye, source.rangeAngle) && shooter.canEntityBeSeen(living)) {
                hitAny = hitAny || living !== shooter
                if (struck.add(MultiPartTargets.creatureOf(living, living).entityId)) {
                    hurt(living, source, realDamage)
                }
            }
        }
        if (!hitAny && shooter is EntityPlayerMP) {
            BulletInteractions.onMelee(shooter, 1 + distance, realDamage)
        }
        (shooter as? EntityPlayer)?.addExhaustion(0.1f)
        if (TaczDebugState.enabled) {
            showRange(eyePos, look, distance, source.rangeAngle)
        }
    }

    /** /tacz debug：用火焰粒子显示近战范围，每半格一个点（上游 GunMeleeDebug.showRange） */
    private fun showRange(eyePos: Vec3d, look: Vec3d, distance: Double, rangeAngle: Float) {
        val world = shooter.world as? WorldServer ?: return
        meleeRangePoints(eyePos, look, distance, rangeAngle).forEach { point ->
            world.spawnParticle(EnumParticleTypes.FLAME, point.x, point.y, point.z, 1, 0.0, 0.0, 0.0, 0.0)
        }
    }

    private fun hurt(target: EntityLivingBase, source: MeleeSource, damage: Float) {
        if (target === shooter) return
        val yawRad = Math.toRadians(shooter.rotationYaw.toDouble())
        target.knockBack(shooter, source.knockback, Math.sin(yawRad), -Math.cos(yawRad))
        val damageSource = if (shooter is EntityPlayer) {
            DamageSource.causePlayerDamage(shooter)
        } else {
            DamageSource.causeMobDamage(shooter)
        }
        target.attackEntityFrom(damageSource, damage)
        // 荆棘、节肢杀手等附魔效果（上游 doEnchantDamageEffects）
        EnchantmentHelper.applyThornEnchantments(target, shooter)
        EnchantmentHelper.applyArthropodEnchantments(shooter, target)
        if (!target.isEntityAlive) return
        for (effect in source.effects) {
            val potion = ForgeRegistries.POTIONS.getValue(effect.effectId) ?: continue
            target.addPotionEffect(
                PotionEffect(potion, maxOf(0, effect.time * 20), maxOf(0, effect.amplifier), false, !effect.hideParticles),
            )
        }
        val world = shooter.world
        if (world is WorldServer) {
            world.spawnParticle(
                EnumParticleTypes.DAMAGE_INDICATOR,
                target.posX, target.posY + target.height * 0.5, target.posZ,
                (damage * 0.5).toInt(), 0.1, 0.0, 0.1, 0.2,
            )
        }
    }

    /** 伤害经由攻击力属性计算（基础值置 0 + 近战伤害），力量/虚弱等效果因此生效（上游 realDamage） */
    internal fun resolveDamage(damage: Float): Float {
        val instance = shooter.getEntityAttribute(SharedMonsterAttributes.ATTACK_DAMAGE) ?: return damage
        val oldBase = instance.baseValue
        val modifier = AttributeModifier(UUID.randomUUID(), "TACZ Melee Damage", damage.toDouble(), 0).setSaved(false)
        return try {
            instance.baseValue = 0.0
            instance.applyModifier(modifier)
            instance.attributeValue.toFloat()
        } finally {
            instance.baseValue = oldBase
            instance.removeModifier(modifier)
        }
    }

    internal companion object {
        /**
         * 上游的锥形判定：球心在视线反方向一倍距离处，目标眼睛到球心的距离不小于总距离（排除身后），
         * 且与视线夹角小于 range_angle 的一半。最远距离由调用方的实体搜索范围（碰撞箱外扩总距离）决定。
         */
        @JvmStatic
        fun isInMeleeCone(eyePos: Vec3d, look: Vec3d, distance: Double, targetEye: Vec3d, rangeAngle: Float): Boolean {
            val eyeVec = look.normalize().scale(distance)
            val centrePos = eyePos.subtract(eyeVec)
            val targetVec = targetEye.subtract(centrePos)
            val targetLength = targetVec.length()
            if (targetLength < distance) return false
            val cos = (targetVec.dotProduct(eyeVec) / (targetLength * distance)).coerceIn(-1.0, 1.0)
            return Math.toDegrees(Math.acos(cos)) < rangeAngle / 2
        }

        /** 眼睛周围边长为 [distance]（四舍五入到整格）的立方体内，落在近战锥形里的点 */
        internal fun meleeRangePoints(eyePos: Vec3d, look: Vec3d, distance: Double, rangeAngle: Float): List<Vec3d> {
            val size = Math.round(distance).toInt()
            if (size <= 0) return emptyList()
            val half = (size / 2).toDouble()
            val steps = 0 until size * 2
            val eyeVec = look.normalize().scale(distance)
            val centre = eyePos.subtract(eyeVec)
            return steps.flatMap { x -> steps.flatMap { y -> steps.map { z -> eyePos.add(x / 2.0 - half, y / 2.0 - half, z / 2.0 - half) } } }
                .filter { point ->
                    // 上游这里用取整后的距离，与伤害判定略有不同
                    val target = point.subtract(centre)
                    val length = target.length()
                    length >= size && Math.toDegrees(Math.acos((target.dotProduct(eyeVec) / (length * size)).coerceIn(-1.0, 1.0))) < rangeAngle / 2
                }
        }

        /** 枪口（刺刀）> 枪托 > 枪械默认近战数据 */
        @JvmStatic
        fun resolveSource(iGun: IGun, stack: ItemStack, gunData: GunCombatData): MeleeSource? {
            for (type in arrayOf(AttachmentType.MUZZLE, AttachmentType.STOCK)) {
                val attachment = GunDataAccessor.getAttachmentMeleeData(iGun.getAttachmentId(stack, type)) ?: continue
                return MeleeSource(
                    attachment.prepTime, attachment.cooldown, attachment.damage, attachment.distance,
                    attachment.rangeAngle, attachment.knockback, attachment.effects,
                )
            }
            val default = gunData.meleeData?.defaultMeleeData ?: return null
            return MeleeSource(
                default.prepTime, default.cooldown, default.damage, default.distance,
                default.rangeAngle, default.knockback, emptyList(),
            )
        }
    }
}
