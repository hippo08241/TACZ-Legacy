package com.tacz.legacy.api.event

import net.minecraft.block.state.IBlockState
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import net.minecraft.util.DamageSource
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.RayTraceResult
import net.minecraft.world.World
import net.minecraftforge.fml.common.eventhandler.Cancelable
import net.minecraftforge.fml.common.eventhandler.Event
import net.minecraftforge.fml.relauncher.Side

/**
 * 扣动扳机时触发（每次扳机仅触发一次，与 [GunFireEvent] 不同）。
 * 与上游 TACZ GunShootEvent 行为保持一致。
 */
@Cancelable
public class GunShootEvent(
    public val shooter: EntityLivingBase,
    public val gunItemStack: ItemStack,
    public val logicalSide: Side,
) : Event()

/**
 * 每发子弹击发时触发（Burst 模式一次扳机可多次触发）。
 * 与上游 TACZ GunFireEvent 行为保持一致。
 */
@Cancelable
public class GunFireEvent(
    public val shooter: EntityLivingBase,
    public val gunItemStack: ItemStack,
    public val logicalSide: Side,
) : Event()

/**
 * 每发子弹成功击发（已经生成子弹）后触发，不可取消（上游 GunFirePostEvent）。
 * 服务端在生成子弹后触发；客户端在本地开火时以及收到其他实体的击发同步时触发。
 */
public class GunFirePostEvent(
    public val shooter: EntityLivingBase,
    public val gunItemStack: ItemStack,
    public val logicalSide: Side,
) : Event()

/**
 * 换弹完成时触发，不可取消（上游 GunFinishReloadEvent）。默认换弹与脚本换弹共用。
 */
public class GunFinishReloadEvent(
    public val entity: EntityLivingBase,
    public val gunItemStack: ItemStack,
    public val logicalSide: Side,
) : Event()

/**
 * 开始换弹时触发。
 * 与上游 TACZ GunReloadEvent 行为保持一致。
 */
@Cancelable
public class GunReloadEvent(
    public val entity: EntityLivingBase,
    public val gunItemStack: ItemStack,
    public val logicalSide: Side,
) : Event()

/**
 * 近战时触发。
 * 与上游 TACZ GunMeleeEvent 行为保持一致。
 */
@Cancelable
public class GunMeleeEvent(
    public val shooter: EntityLivingBase,
    public val gunItemStack: ItemStack,
    public val logicalSide: Side,
) : Event()

/**
 * 切换射击模式时触发，取消后不切换。
 * 与上游 TACZ GunFireSelectEvent 行为保持一致。
 */
@Cancelable
public class GunFireSelectEvent(
    public val shooter: EntityLivingBase,
    public val gunItemStack: ItemStack,
    public val logicalSide: Side,
) : Event()

/**
 * 切枪时触发。
 * 与上游 TACZ GunDrawEvent 行为保持一致。
 */
public class GunDrawEvent(
    public val entity: EntityLivingBase,
    public val previousGunItem: ItemStack,
    public val currentGunItem: ItemStack,
    public val logicalSide: Side,
) : Event()

/** 子弹伤害的两部分：普通伤害与穿甲伤害（上游 GunDamageSourcePart）。 */
public enum class GunDamageSourcePart {
    NON_ARMOR_PIERCING,
    ARMOR_PIERCING,
}

/**
 * 实体被枪械子弹命中的事件，与上游 TACZ EntityHurtByGunEvent 一致：
 * [Pre] 在造成伤害前触发，可取消，也可以修改受击实体、攻击者、枪械、伤害、伤害源与爆头；
 * [Post] 在伤害结算后触发（只针对生物，伤害被抵挡时也会触发）。
 */
public open class EntityHurtByGunEvent(
    public val bullet: Entity?,
    public open val hurtEntity: Entity?,
    public open val attacker: EntityLivingBase?,
    public open val gunId: ResourceLocation,
    public val gunDisplayId: ResourceLocation,
    public open val baseAmount: Float,
    public open val isHeadShot: Boolean,
    public open val headShotMultiplier: Float,
    public val logicalSide: Side,
) : Event() {
    public val amount: Float
        get() = if (isHeadShot) baseAmount * headShotMultiplier else baseAmount

    @Cancelable
    public class Pre(
        bullet: Entity?,
        hurtEntity: Entity?,
        attacker: EntityLivingBase?,
        gunId: ResourceLocation,
        gunDisplayId: ResourceLocation,
        baseAmount: Float,
        normalDamageSource: DamageSource,
        armorPiercingDamageSource: DamageSource,
        isHeadShot: Boolean,
        headShotMultiplier: Float,
        logicalSide: Side,
    ) : EntityHurtByGunEvent(
        bullet = bullet,
        hurtEntity = hurtEntity,
        attacker = attacker,
        gunId = gunId,
        gunDisplayId = gunDisplayId,
        baseAmount = baseAmount,
        isHeadShot = isHeadShot,
        headShotMultiplier = headShotMultiplier,
        logicalSide = logicalSide,
    ) {
        override var hurtEntity: Entity? = hurtEntity
        override var attacker: EntityLivingBase? = attacker
        override var gunId: ResourceLocation = gunId
        override var baseAmount: Float = baseAmount
        override var isHeadShot: Boolean = isHeadShot
        override var headShotMultiplier: Float = headShotMultiplier
        private val damageSources: MutableMap<GunDamageSourcePart, DamageSource> = java.util.EnumMap(
            mapOf(
                GunDamageSourcePart.NON_ARMOR_PIERCING to normalDamageSource,
                GunDamageSourcePart.ARMOR_PIERCING to armorPiercingDamageSource,
            ),
        )

        public fun getDamageSource(part: GunDamageSourcePart): DamageSource = damageSources.getValue(part)

        public fun setDamageSource(part: GunDamageSourcePart, source: DamageSource) {
            damageSources[part] = source
        }
    }

    public class Post(
        bullet: Entity?,
        hurtEntity: Entity?,
        attacker: EntityLivingBase?,
        gunId: ResourceLocation,
        gunDisplayId: ResourceLocation,
        baseAmount: Float,
        isHeadShot: Boolean,
        headShotMultiplier: Float,
        logicalSide: Side,
    ) : EntityHurtByGunEvent(
        bullet = bullet,
        hurtEntity = hurtEntity,
        attacker = attacker,
        gunId = gunId,
        gunDisplayId = gunDisplayId,
        baseAmount = baseAmount,
        isHeadShot = isHeadShot,
        headShotMultiplier = headShotMultiplier,
        logicalSide = logicalSide,
    )
}

/**
 * 实体被枪械子弹击杀时触发。
 */
public class EntityKillByGunEvent(
    public val bullet: Entity?,
    public val killedEntity: EntityLivingBase?,
    public val attacker: EntityLivingBase?,
    public val gunId: ResourceLocation,
    public val gunDisplayId: ResourceLocation,
    public val baseDamage: Float,
    public val isHeadShot: Boolean,
    public val headShotMultiplier: Float,
    public val logicalSide: Side,
) : Event() {
    public val amount: Float
        get() = if (isHeadShot) baseDamage * headShotMultiplier else baseDamage
}

/**
 * 子弹命中方块时、在原版命中处理（靶子等）、爆炸与弹孔之前触发（上游 AmmoHitBlockEvent，仅服务端）。
 * 取消后子弹不处理这次命中，继续飞行（穿过该方块）。
 */
@Cancelable
public class AmmoHitBlockEvent(
    public val world: World,
    public val hitResult: RayTraceResult,
    public val state: IBlockState,
    public val ammo: Entity,
) : Event()

