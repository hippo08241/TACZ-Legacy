package com.tacz.legacy.addon.npc

import com.tacz.legacy.api.entity.ReloadState
import com.tacz.legacy.api.entity.ShootResult
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.ai.EntityAIBase
import net.minecraft.entity.ai.EntityAITarget
import net.minecraft.entity.ai.RandomPositionGenerator
import net.minecraft.util.math.Vec3d
import java.util.function.Supplier

/** 接近目标并开枪（移植自上游 FireAtNearestTargetGoal）。打空后换弹，换弹和拉栓时离开近处的敌人 */
internal class NpcGunGoal(private val npc: EntityGunnerNpc) : EntityAIBase() {
    private enum class State { EMPTY, RELOADING, LOADED, READY }

    private var state: State = State.EMPTY
    private var seeTime: Int = 0
    private var burst: Int = 0
    private var pathDelay: Int = 0

    /** 距离下一次连射的 tick 数 */
    var attackDelay: Int = 0

    init {
        mutexBits = MOVE or LOOK
    }

    override fun shouldExecute(): Boolean = npc.isActive && npc.attackTarget?.isEntityAlive == true && npc.isHoldingGun

    override fun resetTask() {
        npc.operator.aim(false)
        npc.navigator.clearPath()
        seeTime = 0
    }

    override fun updateTask() {
        val target = npc.attackTarget ?: return
        val visible = npc.entitySenses.canSee(target)
        if (visible != seeTime > 0) {
            seeTime = 0
        }
        seeTime += if (visible) 1 else -1

        val distance = npc.getDistanceSq(target)
        move(target, distance)
        if (distance <= MELEE_DISTANCE_SQ && npc.hasMelee()) {
            return
        }
        npc.lookHelper.setLookPositionWithEntity(target, 30f, 30f)
        operate(target, distance, visible)
    }

    private fun move(target: EntityLivingBase, distance: Double) {
        val range = LegacyConfigManager.addons.npc.attackRange
        if ((state == State.RELOADING || npc.operator.getSynIsBolting()) && distance < range * range && !(distance <= CLOSE_SQ && npc.hasMelee())) {
            if (npc.navigator.noPath()) {
                RandomPositionGenerator.findRandomTargetBlockAwayFrom(npc, 12, 7, Vec3d(target.posX, target.posY, target.posZ))
                    ?.let { npc.navigator.tryMoveToXYZ(it.x, it.y, it.z, RETREAT_SPEED) }
            }
            return
        }
        if ((distance > range * range || seeTime < 5) && attackDelay <= 0) {
            if (--pathDelay <= 0) {
                npc.navigator.tryMoveToEntityLiving(target, if (state == State.EMPTY) 1.0 else 0.8)
                pathDelay = 20 + npc.rng.nextInt(21)
            }
        } else {
            pathDelay = 0
            npc.navigator.clearPath()
        }
    }

    private fun operate(target: EntityLivingBase, distance: Double, visible: Boolean) {
        val operator = npc.operator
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
                burst = GunHandling.of(npc).burst(npc.rng.nextInt(3))
                operator.aim(distance > 10.0)
            }
            State.READY -> if (visible) {
                shoot(distance)
            }
        }
        if (!target.isEntityAlive) {
            npc.attackTarget = null
        }
    }

    private fun shoot(distance: Double) {
        val operator = npc.operator
        val spread = LegacyConfigManager.addons.npc.extraInaccuracy
        fun off(): Float = if (spread <= 0.0) 0f else ((npc.rng.nextDouble() * 2 - 1) * spread).toFloat()
        val pitch = npc.rotationPitch + off()
        val yaw = npc.rotationYawHead + off()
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
        val pause = GunHandling.of(npc).cooldown * npc.rng.nextInt(6) + minOf(distance / 12, 8.0).toInt() + 5
        attackDelay = (pause * LegacyConfigManager.addons.npc.fireDelayMultiplier).toInt()
    }

    private companion object {
        const val MOVE: Int = 1
        const val LOOK: Int = 2
        const val RETREAT_SPEED: Double = 1.25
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
        fun of(npc: EntityGunnerNpc): GunHandling {
            val gun = npc.heldItemMainhand
            val type = (gun.item as? IGun)?.let { TACZGunPackRuntimeRegistry.getSnapshot().guns[it.getGunId(gun)]?.index?.type }
            return values().firstOrNull { it.type.equals(type, ignoreCase = true) } ?: OTHER
        }
    }
}

/** 附近的同伴挨打时，攻击打它的人（移植自上游 AlertAlliesGoal） */
internal class NpcHelpAlliesGoal(private val npc: EntityGunnerNpc) : EntityAITarget(npc, false, false) {
    private var attacker: EntityLivingBase? = null

    override fun shouldExecute(): Boolean {
        // 目标 AI 每 3 tick 检查一次；找同伴要遍历附近的生物，所以降低频率
        if (!npc.isActive || npc.attackTarget != null || npc.rng.nextInt(CHECK_CHANCE) != 0) {
            return false
        }
        attacker = npc.world.getEntitiesWithinAABB(EntityLivingBase::class.java, npc.entityBoundingBox.grow(24.0, 8.0, 24.0)) {
            it != null && it !== npc && it.revengeTarget != null && npc.isAlliedWith(it)
        }.mapNotNull(EntityLivingBase::getRevengeTarget).firstOrNull { it !== npc && !npc.isAlliedWith(it) && isSuitableTarget(it, false) }
        return attacker != null
    }

    override fun startExecuting() {
        npc.attackTarget = attacker
        super.startExecuting()
    }

    private companion object {
        const val CHECK_CHANCE: Int = 4
    }
}
