package com.tacz.legacy.addon.npc

import com.tacz.legacy.addon.mobgun.GunAttackGoal
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.ai.EntityAITarget

/** NPC 用枪攻击选中的目标 */
internal class NpcGunGoal(private val npc: EntityGunnerNpc) : GunAttackGoal(npc, { LegacyConfigManager.addons.npc }) {
    override val canUseGun: Boolean
        get() = npc.isActive && isHoldingGun

    override val target: EntityLivingBase?
        get() = npc.attackTarget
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
