package com.tacz.legacy.addon.mobgun

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.entity.ReloadState
import com.tacz.legacy.api.entity.ShootResult
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.entity.shooter.LivingEntityMelee
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.entity.EntityCreature
import net.minecraft.entity.EntityLiving
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.ai.EntityAIBase
import net.minecraft.entity.ai.RandomPositionGenerator
import net.minecraft.util.math.Vec3d
import java.util.function.Supplier

/** 用枪攻击的生物可以调整的数值 */
internal interface GunnerSettings {
    /** 走到离目标这么近为止（方块） */
    val attackRange: Double

    /** 额外的瞄准误差（度） */
    val extraInaccuracy: Double

    /** 两次连射之间停顿的倍率 */
    val fireDelayMultiplier: Double
}

/**
 * 接近目标并用手里的枪攻击（移植自 TACZ: NPCs 的 FireAtNearestTargetGoal，MIT，Copyright (c) 2024 Corrinedev）。
 * 打空后换弹，换弹和拉栓时离开近处的敌人，敌人贴身时用枪近战。
 *
 * 由 NPC 和拿着枪的普通生物共用。除了作为 AI 任务，还要每 tick 调用 [tick]。
 */
internal abstract class GunAttackGoal(protected val mob: EntityLiving, private val settings: () -> GunnerSettings) : EntityAIBase() {
    private enum class State { EMPTY, RELOADING, LOADED, READY }

    private var state: State = State.EMPTY
    private var seeTime: Int = 0
    private var burst: Int = 0
    private var pathDelay: Int = 0
    private var meleeCooldown: Int = 0

    /** 距离下一次连射的 tick 数 */
    private var attackDelay: Int = 0

    /** 会走路的生物才能接近和后退；其他生物（恶魂、史莱姆等）保留原来的移动方式，只负责开枪 */
    private val walker: EntityCreature? = mob as? EntityCreature

    private val operator: IGunOperator
        get() = IGunOperator.fromLivingEntity(mob)

    protected val isHoldingGun: Boolean
        get() = mob.heldItemMainhand.item is IGun

    /** 现在能不能用手里的枪攻击 */
    protected abstract val canUseGun: Boolean

    protected abstract val target: EntityLivingBase?

    init {
        mutexBits = if (walker != null) MOVE or LOOK else 0
    }

    override fun shouldExecute(): Boolean = canUseGun && target?.isEntityAlive == true

    override fun resetTask() {
        operator.aim(false)
        walker?.navigator?.clearPath()
        seeTime = 0
    }

    /** 每 tick 调用，不管任务是否在执行 */
    open fun tick() {
        if (!canUseGun) {
            return
        }
        // 手动枪机的枪每发之后拉栓；其他枪在 bolt() 里直接返回
        operator.bolt()
        tickMelee()
    }

    /** 手里的枪有没有近战攻击（刺刀、枪托或枪本身） */
    private fun hasMelee(): Boolean {
        val gun = mob.heldItemMainhand
        val iGun = gun.item as? IGun ?: return false
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(gun)) ?: return false
        return LivingEntityMelee.resolveSource(iGun, gun, gunData) != null
    }

    /** 敌人走到身边时用枪近战，冷却期间继续贴上去 */
    private fun tickMelee() {
        val target = target ?: return
        val distance = mob.getDistanceSq(target)
        if (meleeCooldown <= 0 && distance > MELEE_RANGE_SQ || !hasMelee()) {
            return
        }
        if (distance <= MELEE_RANGE_SQ) {
            mob.faceEntity(target, 15f, 15f)
        }
        if (meleeCooldown > 0) {
            meleeCooldown--
            walker?.moveHelper?.setMoveTo(target.posX, target.posY, target.posZ, 1.2)
        } else if (distance <= MELEE_RANGE_SQ && operator.getSynMeleeCoolDown() == 0L && mob.entitySenses.canSee(target)) {
            meleeCooldown = 15 + mob.rng.nextInt(10)
            attackDelay = (meleeCooldown * 1.3).toInt()
            operator.melee()
        }
    }

    override fun updateTask() {
        val target = target ?: return
        val visible = mob.entitySenses.canSee(target)
        if (visible != seeTime > 0) {
            seeTime = 0
        }
        seeTime += if (visible) 1 else -1

        val distance = mob.getDistanceSq(target)
        walker?.let { move(it, target, distance) }
        if (distance <= MELEE_DISTANCE_SQ && hasMelee()) {
            return
        }
        lookAt(target)
        operate(target, distance, visible)
    }

    protected open fun lookAt(target: EntityLivingBase): Unit = mob.lookHelper.setLookPositionWithEntity(target, 30f, 30f)

    private fun move(walker: EntityCreature, target: EntityLivingBase, distance: Double) {
        val range = settings().attackRange
        if ((state == State.RELOADING || operator.getSynIsBolting()) && distance < range * range && !(distance <= CLOSE_SQ && hasMelee())) {
            if (walker.navigator.noPath()) {
                RandomPositionGenerator.findRandomTargetBlockAwayFrom(walker, 12, 7, Vec3d(target.posX, target.posY, target.posZ))
                    ?.let { walker.navigator.tryMoveToXYZ(it.x, it.y, it.z, RETREAT_SPEED) }
            }
            return
        }
        if ((distance > range * range || seeTime < 5) && attackDelay <= 0) {
            if (--pathDelay <= 0) {
                walker.navigator.tryMoveToEntityLiving(target, if (state == State.EMPTY) 1.0 else 0.8)
                pathDelay = 20 + mob.rng.nextInt(21)
            }
        } else {
            pathDelay = 0
            walker.navigator.clearPath()
        }
    }

    private fun operate(target: EntityLivingBase, distance: Double, visible: Boolean) {
        val operator = operator
        when (state) {
            State.EMPTY -> {
                operator.reload()
                state = State.RELOADING
            }
            State.RELOADING -> when (operator.getDataHolder().reloadStateType) {
                ReloadState.StateType.NOT_RELOADING,
                ReloadState.StateType.EMPTY_RELOAD_FINISHING,
                ReloadState.StateType.TACTICAL_RELOAD_FINISHING,
                -> {
                    state = State.LOADED
                    rest(distance)
                }
                else -> Unit
            }
            State.LOADED -> if (--attackDelay <= 0) {
                state = State.READY
                burst = GunHandling.of(mob).burst(mob.rng.nextInt(3))
                operator.aim(distance > 10.0)
            }
            State.READY -> if (visible) {
                shoot(distance)
            }
        }
        if (!target.isEntityAlive) {
            onTargetKilled()
        }
    }

    protected open fun onTargetKilled() {
        mob.attackTarget = null
    }

    private fun shoot(distance: Double) {
        val operator = operator
        val spread = settings().extraInaccuracy
        fun off(): Float = if (spread <= 0.0) 0f else ((mob.rng.nextDouble() * 2 - 1) * spread).toFloat()
        val pitch = mob.rotationPitch + off()
        val yaw = mob.rotationYawHead + off()
        when (operator.shoot(Supplier { pitch }, Supplier { yaw }, GunTime.nowMillis() - operator.getDataHolder().baseTimestamp)) {
            ShootResult.NO_AMMO -> state = State.EMPTY
            ShootResult.SUCCESS -> if (--burst <= 0) {
                rest(distance)
                state = State.LOADED
            }
            // 切枪、拉栓、冷却中等：下一 tick 再试
            else -> Unit
        }
    }

    private fun rest(distance: Double) {
        val pause = GunHandling.of(mob).cooldown * mob.rng.nextInt(6) + minOf(distance / 12, 8.0).toInt() + 5
        attackDelay = (pause * settings().fireDelayMultiplier).toInt()
    }

    private companion object {
        const val MOVE: Int = 1
        const val LOOK: Int = 2
        const val RETREAT_SPEED: Double = 1.25
        const val MELEE_RANGE_SQ: Double = 4.5

        /** 目标近到这个程度时只用近战 */
        const val MELEE_DISTANCE_SQ: Double = 3.0

        /** 近战攻击会贴上去的距离，此时不后退 */
        const val CLOSE_SQ: Double = 9.0
    }
}

/** 各类枪的连射数和间隔（上游 getStateBurst / getStateRangedCooldown） */
internal enum class GunHandling(private val type: String, val cooldown: Int, private val maxBurst: Int) {
    PISTOL("pistol", 3, 2),
    RIFLE("rifle", 2, 1),
    DMR("dmr", 5, 1),
    SNIPER("sniper", 8, 1),
    SHOTGUN("shotgun", 5, 1),
    SMG("smg", 2, 3),
    MG("mg", 4, 3),
    RPG("rpg", 12, 1),
    OTHER("", 5, 1),
    ;

    /** @param roll 0–2 的随机数 */
    fun burst(roll: Int): Int = 1 + roll % maxBurst

    companion object {
        fun of(shooter: EntityLivingBase): GunHandling {
            val gun = shooter.heldItemMainhand
            val type = (gun.item as? IGun)?.let { TACZGunPackRuntimeRegistry.getSnapshot().guns[it.getGunId(gun)]?.index?.type }
            return values().firstOrNull { it.type.equals(type, ignoreCase = true) } ?: OTHER
        }
    }
}
