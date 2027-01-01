package com.tacz.legacy.addon.tweaks.bullet

import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.entity.BulletBlockRules
import com.tacz.legacy.common.entity.BulletDamageSources
import com.tacz.legacy.common.entity.EntityKineticBullet
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.init.Blocks
import net.minecraft.init.SoundEvents
import net.minecraft.inventory.EntityEquipmentSlot
import net.minecraft.item.EnumAction
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumHand
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.math.Vec3d
import net.minecraft.world.World
import net.minecraft.world.WorldServer
import net.minecraftforge.event.ForgeEventFactory
import kotlin.math.exp

/** 按规则处理子弹与近战对方块、实体、盾牌的作用（上游 BulletInteractionManager、MeleeInteractionManager） */
internal object BulletInteractions {
    class Result(val pierce: Boolean, val finished: Boolean) {
        val outcome: HitOutcome get() = if (finished) HitOutcome.FINISH else if (pierce) HitOutcome.PIERCE else HitOutcome.HIT
    }

    // ---- 方块 ----

    fun onBlock(world: WorldServer, bullet: EntityKineticBullet, state: BulletRuleState, hit: RayTraceResult, block: IBlockState): Result {
        val at = hit.hitVec
        val pos = hit.blockPos
        val rule = BulletRules.find(BulletRules.blocks, { bullet.shotAt(at) }, { bulletInteractions }) { rule -> rule.blocks.anyOrEmpty { it.test(world, pos, block) } }
            ?: BlockInteraction.DEFAULT
        val broken = breaks(world, pos, block, rule.blockBreak, bullet.damageAt(at), bullet.armorIgnoreValue) &&
            breakBlock(world, pos, block, rule.blockBreak, bullet.thrower)
        val pierce = pierces(bullet, rule.pierce, rule.gunPierce, broken, at) { ++state.piercedBlocks }
        if (pierce) {
            state.addDamageModifier(DamageModifier(-rule.pierce.damageFalloff, rule.pierce.damageMultiplier))
            if (!broken && rule.pierce.renderBulletHole) {
                bullet.sendBulletHole(hit)
            }
        }
        return Result(pierce, broken)
    }

    /** 这一发（或累积到这一发）能否打坏方块 */
    private fun breaks(world: WorldServer, pos: BlockPos, block: IBlockState, rule: BlockBreak, damage: Float, armorIgnore: Float): Boolean {
        if (rule.type == BlockBreak.Type.NEVER) {
            return false
        }
        val hardness = block.getBlockHardness(world, pos)
        if (!rule.accepts(block, hardness)) {
            return false
        }
        return when (rule.type) {
            BlockBreak.Type.NEVER -> false
            BlockBreak.Type.INSTANT -> true
            BlockBreak.Type.COUNT -> BlockBreakProgress.add(world, pos, 1f / rule.count)
            BlockBreak.Type.FIXED_DAMAGE, BlockBreak.Type.DYNAMIC_DAMAGE -> {
                val progress = breakProgress(rule.damageOf(damage), armorIgnore, hardness)
                if (rule.accumulate) BlockBreakProgress.add(world, pos, progress) else progress >= 1f
            }
        }
    }

    /**
     * 一次伤害相当于空手（在空中，所以速度是 0.2）加上伤害值的挖掘速度挖 1 tick，穿甲降低方块的硬度。
     * 与上游用假玩家计算的结果相同，只是不触发挖掘速度事件。
     */
    internal fun breakProgress(damage: Float, armorIgnore: Float, hardness: Float): Float = when {
        hardness < 0f -> 0f
        hardness == 0f -> 1f
        else -> (0.2f + damage).coerceAtLeast(0f) / (hardness * exp(-2f * armorIgnore)) / 30f
    }

    /** @return 是否真的破坏了；领地保护等可以阻止 */
    private fun breakBlock(world: World, pos: BlockPos, block: IBlockState, rule: BlockBreak, shooter: EntityLivingBase?): Boolean {
        if (!BulletBlockRules.mayBreak(world, pos, block, shooter) || !world.destroyBlock(pos, rule.drop)) {
            return false
        }
        if (rule.replaceWith.block !== Blocks.AIR) {
            world.setBlockState(pos, rule.replaceWith, 3)
        }
        return true
    }

    /** 近战没有打到任何实体时 */
    fun onMelee(player: EntityPlayerMP, reach: Double, damage: Float) {
        if (Tweaks.config == null || BulletRules.melee.isEmpty()) {
            return
        }
        val gun = player.heldItemMainhand
        val gunId = (gun.item as? IGun)?.getGunId(gun) ?: return
        val world = player.serverWorld
        val eye = player.getPositionEyes(1f)
        val hit = world.rayTraceBlocks(eye, eye.add(player.getLook(1f).scale(reach)), false, false, false)?.takeIf { it.typeOfHit == RayTraceResult.Type.BLOCK } ?: return
        val pos = hit.blockPos
        val block = world.getBlockState(pos)
        val rule = BulletRules.find(BulletRules.melee, { Shot(null, gunId, damage) }, { meleeInteractions }) { rule ->
            rule.blocks.anyOrEmpty { it.test(world, pos, block) }
        } ?: return
        if (breaks(world, pos, block, rule.blockBreak, damage, 0f)) {
            breakBlock(world, pos, block, rule.blockBreak, player)
        }
    }

    // ---- 实体 ----

    fun entityRule(bullet: EntityKineticBullet, at: Vec3d, target: Entity): EntityInteraction =
        BulletRules.find(BulletRules.entities, { bullet.shotAt(at) }, { bulletInteractions }) { rule -> rule.entities.anyOrEmpty { it.test(target) } }
            ?: EntityInteraction.DEFAULT

    fun afterEntity(bullet: EntityKineticBullet, state: BulletRuleState, rule: EntityInteraction, at: Vec3d, killed: Boolean): Result {
        // 爆炸弹已经在命中时爆炸
        val pierce = !bullet.isDead && pierces(bullet, rule.pierce, rule.gunPierce, killed, at) { ++state.piercedEntities }
        if (pierce) {
            state.addDamageModifier(DamageModifier(-rule.pierce.damageFalloff, rule.pierce.damageMultiplier))
        }
        return Result(pierce, killed)
    }

    private inline fun pierces(bullet: EntityKineticBullet, rule: Pierce, gun: GunPierce, finished: Boolean, at: Vec3d, count: () -> Int): Boolean {
        val left = if (gun.consume) bullet.consumePierce() else bullet.pierceLeft
        if (gun.required && left <= 0) {
            return false
        }
        val able = when (rule.type) {
            Pierce.Type.NEVER -> false
            Pierce.Type.DEFAULT -> true
            Pierce.Type.COUNT -> count() < rule.count
            Pierce.Type.DAMAGE -> bullet.damageAt(at) > 0f
        }
        return able && (finished || !rule.conditional)
    }

    // ---- 盾牌 ----

    /**
     * 目标正举着盾牌朝向子弹时，算出透过盾牌的伤害，并处理盾牌的耐久与冷却。
     *
     * 启用附加内容后，连穿甲伤害也会被挡住，刚举起的盾牌也有效（上游相同）。没有适用的规则时全部挡下，盾牌按原版损耗。
     * 剩下的伤害带上“不能再被盾牌挡住”的标记照常结算，所以盔甲仍然有效。
     *
     * @return 仍要造成的伤害
     */
    fun onShield(bullet: EntityKineticBullet, target: Entity, damage: Float, sources: List<BulletDamageSources.Bullet>, at: Vec3d): Float {
        if (damage <= 0f || target !is EntityLivingBase || !isBlocking(target, Vec3d(bullet.posX, bullet.posY, bullet.posZ))) {
            return damage
        }
        val shield = target.activeItemStack
        val rule = BulletRules.find(BulletRules.shields, { bullet.shotAt(at) }, { bulletInteractions }) { it.accepts(shield) }
        val passing = rule?.passing(damage) ?: 0f
        val vanillaDamage = 1 + damage.toInt()
        val wear = when {
            rule == null -> if (damage >= 3f) vanillaDamage else 0
            rule.durabilityConditional && passing <= 0f -> 0
            else -> rule.durabilityDamage(vanillaDamage)
        }
        target.world.setEntityState(target, SHIELD_BLOCK)
        if (target is EntityPlayer) {
            damageShield(target, shield, wear)
        }
        if (rule != null && target is EntityPlayer && rule.disableTicks > 0 && !(rule.disableConditional && passing <= 0f) &&
            target.world.rand.nextFloat() < rule.disableChance
        ) {
            target.cooldownTracker.setCooldown(shield.item, rule.disableTicks)
            target.resetActiveHand()
            target.world.setEntityState(target, SHIELD_BREAK)
        }
        sources.forEach { it.ignoresShield = true }
        return passing
    }

    /** 原版 canBlockDamageSource 的方向判断，不要求举盾满 5 tick */
    private fun isBlocking(target: EntityLivingBase, from: Vec3d): Boolean {
        val stack = target.activeItemStack
        if (!target.isHandActive || stack.isEmpty || stack.item.getItemUseAction(stack) != EnumAction.BLOCK) {
            return false
        }
        val toTarget = target.positionVector.subtract(from).normalize()
        return Vec3d(toTarget.x, 0.0, toTarget.z).dotProduct(target.getLook(1f)) < 0.0
    }

    /** 原版 EntityPlayer#damageShield */
    private fun damageShield(player: EntityPlayer, shield: ItemStack, damage: Int) {
        if (damage <= 0) {
            return
        }
        val before = shield.copy()
        val hand = player.activeHand
        shield.damageItem(damage, player)
        if (!shield.isEmpty) {
            return
        }
        ForgeEventFactory.onPlayerDestroyItem(player, before, hand)
        player.setItemStackToSlot(if (hand == EnumHand.MAIN_HAND) EntityEquipmentSlot.MAINHAND else EntityEquipmentSlot.OFFHAND, ItemStack.EMPTY)
        player.resetActiveHand()
        player.playSound(SoundEvents.ITEM_SHIELD_BREAK, 0.8f, 0.8f + player.world.rand.nextFloat() * 0.4f)
    }

    // EntityLivingBase#handleStatusUpdate 的编号：播放格挡声、盾牌被打掉的声音
    private const val SHIELD_BLOCK: Byte = 29
    private const val SHIELD_BREAK: Byte = 30
}
