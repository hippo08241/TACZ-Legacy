package com.tacz.legacy.integration.srparasites

import com.tacz.legacy.integration.OptionalIntegration
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.util.DamageSource
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.event.entity.living.LivingAttackEvent
import net.minecraftforge.fml.common.Loader
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/**
 * Scape and Run: Parasites：寄生体对受到的伤害逐渐适应，每个名称一份。
 *
 * 1.9.11 到 1.10.9 用玩家手里物品的 ID 作为名称，而所有的枪都是同一个物品，适应了一把枪就适应了所有的枪；
 * 1.10.10 的子弹则用伤害类型名。这里不判断是哪一种：造成伤害时把我们的那一份同时放在它可能查找的几个名称下，
 * 它查完以后再合并回我们自己的名称（见 [BorrowedAdaptation]）。只使用它公开的列表，不修改它的代码。
 *
 * 以 1.9.21 与 1.10.9 为准。1.9.1 本来就按伤害类型名适应，而且名称数量达到上限后连已有的点数也不再增加，
 * 多放一份会妨碍它学习，所以不支持（找不到它的类时自动停用，子弹仍按伤害类型名区分）。
 */
internal object ParasiteAdaptationCompat {
    private const val MOD_ID: String = "srparasites"

    private val integration = OptionalIntegration(MOD_ID)
    private var current: Attack? = null

    private class Attack(val target: Entity, val borrowed: BorrowedAdaptation)

    fun init() {
        if (Loader.isModLoaded(MOD_ID)) {
            MinecraftForge.EVENT_BUS.register(this)
        }
    }

    /** 执行 [attack]，期间 [target] 对这次伤害的适应记在 [name] 上 */
    fun attack(target: Entity, source: DamageSource, name: String, attack: () -> Boolean): Boolean {
        val adaptation = integration.call(null) { ParasiteAdaptationBridge.adaptationOf(target) } ?: return attack()
        val borrowed = BorrowedAdaptation(adaptation.names, adaptation.points, name, namesSrpMayUse(source) - name)
        val outer = current
        current = Attack(target, borrowed)
        try {
            return attack()
        } finally {
            borrowed.giveBack()
            current = outer
        }
    }

    /** 它在这之前已经查完并学习过；死亡时会把适应传给群落，必须先恢复名称 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun onLivingAttack(event: LivingAttackEvent) {
        current?.takeIf { it.target === event.entityLiving }?.borrowed?.giveBack()
    }

    /** 它可能用来查找适应的名称。其他生物开的枪它按生物的种类适应，保持不变 */
    internal fun namesSrpMayUse(source: DamageSource): Set<String> {
        val shooter = source.immediateSource as? EntityLivingBase ?: source.trueSource as? EntityLivingBase
            ?: return setOf(source.damageType)
        if (shooter !is EntityPlayer) {
            return emptySet()
        }
        return setOfNotNull(shooter.heldItemMainhand.item.registryName?.toString(), source.damageType)
    }
}
