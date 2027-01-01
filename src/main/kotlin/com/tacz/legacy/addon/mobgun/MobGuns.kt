package com.tacz.legacy.addon.mobgun

import com.tacz.legacy.addon.npc.EntityGunnerNpc
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.entity.BulletDamageSources
import com.tacz.legacy.common.entity.shooter.ShooterDataHolder
import net.minecraft.entity.EntityList
import net.minecraft.entity.EntityLiving
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.SharedMonsterAttributes
import net.minecraft.entity.ai.EntityAITarget
import net.minecraft.item.ItemStack
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.event.entity.living.LivingHurtEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/**
 * 附加内容：普通生物（僵尸、骷髅、动物，以及其他模组的生物）用主手里的枪攻击。
 *
 * 只有拿到枪的生物才会多出一个 AI 任务，所以不影响其他生物的开销。没有 AI 的生物（NoAI、末影龙等）不会开枪。
 */
internal object MobGuns {
    /** 比原版的任务都优先，这样拿着枪时不会再用拳头或弓攻击 */
    private const val PRIORITY: Int = -1

    val config: MobGunConfig
        get() = LegacyConfigManager.addons.mobGuns

    fun init(): Unit = MinecraftForge.EVENT_BUS.register(this)

    /** 服务端每 tick 为手里有枪的生物调用 */
    fun tick(mob: EntityLiving, data: ShooterDataHolder) {
        if (!config.enabled || mob is EntityGunnerNpc) {
            return
        }
        val goal = data.mobGunGoal ?: MobGunGoal(mob).also {
            data.mobGunGoal = it
            mob.tasks.addTask(PRIORITY, it)
        }
        goal.tick()
    }

    /** 生物没有背包，按设置弹药无限 */
    fun hasEndlessAmmo(shooter: EntityLivingBase): Boolean = shooter is EntityLiving && config.enabled && config.endlessAmmo

    fun canUseGun(mob: EntityLiving): Boolean {
        val config = config
        val gun = mob.heldItemMainhand
        val iGun = gun.item as? IGun ?: return false
        if (!config.enabled || config.excludedEntities.isNotEmpty() && EntityList.getKey(mob).toString() in config.excludedEntities) {
            return false
        }
        return config.endlessAmmo || iGun.getCurrentAmmoCount(gun) > 0 || iGun.hasBulletInBarrel(gun)
    }

    /** 会捡东西的生物能不能捡起 [stack]。NPC 有自己的设置 */
    @JvmStatic
    fun mayPickUp(mob: EntityLiving, stack: ItemStack): Boolean =
        mob is EntityGunnerNpc || stack.item !is IGun || !config.enabled || config.pickUpGuns

    @SubscribeEvent
    fun onHurt(event: LivingHurtEvent) {
        val multiplier = config.damageMultiplier
        val shooter = event.source.trueSource
        if (multiplier == 1.0 || !config.enabled || shooter !is EntityLiving || shooter is EntityGunnerNpc || shooter.heldItemMainhand.item !is IGun) {
            return
        }
        // 子弹（对末影人等以射手为直接来源），以及枪打出的爆炸；不包括近战
        if (event.source.damageType.startsWith(BulletDamageSources.TYPE_PREFIX) || event.source.immediateSource !== shooter) {
            event.amount *= multiplier.toFloat()
        }
    }
}

internal class MobGunGoal(mob: EntityLiving) : GunAttackGoal(mob, MobGuns::config) {
    /** 自己没有敌人的生物（动物、村民等）挨打后要还击的对象 */
    private var provoker: EntityLivingBase? = null

    override val canUseGun: Boolean
        get() = MobGuns.canUseGun(mob)

    override val target: EntityLivingBase?
        get() = mob.attackTarget ?: provoker

    override fun tick() {
        updateProvoker()
        super.tick()
    }

    private fun updateProvoker() {
        if (!MobGuns.config.fightBack) {
            provoker = null
            return
        }
        mob.revengeTarget?.let { provoker = it }
        val enemy = provoker ?: return
        val range = mob.getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE)?.attributeValue ?: DEFAULT_RANGE
        if (enemy.world !== mob.world || mob.getDistanceSq(enemy) > range * range || !EntityAITarget.isSuitableTarget(mob, enemy, false, false)) {
            provoker = null
        }
    }

    /** 瞄准身体中间。原版的“看着目标”是看着眼睛，每一枪都会爆头 */
    override fun lookAt(target: EntityLivingBase): Unit =
        mob.lookHelper.setLookPosition(target.posX, target.posY + target.height * BODY_HEIGHT, target.posZ, 30f, 30f)

    override fun onTargetKilled() {
        super.onTargetKilled()
        provoker = null
    }

    private companion object {
        const val DEFAULT_RANGE: Double = 16.0
        const val BODY_HEIGHT: Double = 0.6
    }
}
