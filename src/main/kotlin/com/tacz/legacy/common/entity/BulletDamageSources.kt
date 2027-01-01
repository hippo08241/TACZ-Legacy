package com.tacz.legacy.common.entity

import com.tacz.legacy.common.config.AdaptationBasis
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.util.DamageSource
import net.minecraft.util.EntityDamageSource
import net.minecraft.util.EntityDamageSourceIndirect
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.Vec3d
import net.minecraft.util.text.ITextComponent
import net.minecraft.util.text.TextComponentTranslation

/**
 * 子弹伤害源。
 *
 * 伤害类型名按设置 AdaptationBasis 以弹药、枪的分类或枪区分（见 [typeFor]），以兼容 SRP 等按伤害类型名做伤害适应的模组；
 * 死亡信息则统一使用上游的 `death.attack.tacz.bullet`（按类型名拼出的键没有翻译）。
 * 与上游 tacz:bullet 伤害类型一致：不算作弹射物伤害（弹射物保护不减免），饥饿消耗 0.05。
 */
internal object BulletDamageSources {
    internal const val DEATH_MESSAGE_KEY: String = "death.attack.tacz.bullet"
    /** 所有子弹的伤害类型名都以此开头 */
    internal const val TYPE_PREFIX: String = "tacz_bullet_"
    private const val HUNGER_DAMAGE: Float = 0.05f

    private val UNSAFE: Regex = Regex("[^a-zA-Z0-9_]")

    /**
     * 伤害类型名：同一个名称共用一份伤害适应。
     * `tacz_bullet_<弹药>`、`tacz_bullet_type_<分类>` 或 `tacz_bullet_gun_<枪>`；枪包里找不到这把枪的分类时按枪区分。
     */
    internal fun typeFor(
        ammoId: ResourceLocation,
        gunId: ResourceLocation,
        basis: AdaptationBasis = LegacyConfigManager.compat.adaptationBasis,
        gunType: (ResourceLocation) -> String? = { TACZGunPackRuntimeRegistry.getSnapshot().guns[it]?.index?.type },
    ): String {
        val gun = "gun_${gunId.namespace}_${gunId.path}"
        val name = when (basis) {
            AdaptationBasis.AMMO -> "${ammoId.namespace}_${ammoId.path}"
            AdaptationBasis.GUN_TYPE -> gunType(gunId)?.takeUnless(String::isBlank)?.let { "type_$it" } ?: gun
            AdaptationBasis.GUN -> gun
        }
        return TYPE_PREFIX + name.replace(UNSAFE, "_")
    }

    /**
     * @param type 伤害类型名，见 [typeFor]
     * @param directFromOwner 为 true 时以射手作为直接伤害来源（给会躲避间接伤害的实体，例如 1.12 的末影人）
     * @param ignoreInvulnerability 为 true 时与虚空伤害一样无视无敌状态、创造模式和不死图腾（上游 tacz:bullet_void）
     */
    internal fun create(
        type: String,
        bullet: Entity,
        owner: Entity?,
        ignoreArmor: Boolean,
        directFromOwner: Boolean,
        ignoreInvulnerability: Boolean = false,
    ): DamageSource {
        val source: DamageSource = if (directFromOwner && owner != null) {
            Direct(type, owner, ignoreInvulnerability)
        } else {
            Indirect(type, bullet, owner, ignoreInvulnerability)
        }
        if (ignoreInvulnerability) source.setDamageAllowedInCreativeMode()
        return if (ignoreArmor) source.setDamageBypassesArmor() else source
    }

    internal fun deathMessage(victim: EntityLivingBase, killer: Entity?): ITextComponent {
        val killerName = killer?.displayName
        val held = (killer as? EntityLivingBase)?.heldItemMainhand
        return if (killerName != null && held != null && !held.isEmpty && held.hasDisplayName()) {
            TextComponentTranslation("$DEATH_MESSAGE_KEY.item", victim.displayName, killerName, held.textComponent)
        } else {
            TextComponentTranslation(DEATH_MESSAGE_KEY, victim.displayName, killerName ?: victim.displayName)
        }
    }

    /** 子弹的伤害源。弹射物保护对子弹的作用见 Tweaks.isReducedByProjectileProtection */
    internal interface Bullet {
        /** 下一次询问 isProjectile 时回答“是”（见 FirstAidCompat） */
        fun answerProjectileOnce()

        /** 盾牌已经处理过这次伤害（见 BulletInteractions.onShield），剩下的不再被盾牌挡住，盔甲仍然有效 */
        var ignoresShield: Boolean
    }

    // 实体的无敌标记只放过虚空伤害（按对象比较）和创造模式玩家的伤害，所以无视无敌时让 isCreativePlayer 返回 true

    private class Indirect(type: String, bullet: Entity, owner: Entity?, private val ignoreInvulnerability: Boolean) :
        EntityDamageSourceIndirect(type, bullet, owner), Bullet {
        private var projectileOnce = false
        override var ignoresShield: Boolean = false

        // 原版只有知道伤害来自哪里时才能用盾牌挡住
        override fun getDamageLocation(): Vec3d? = if (ignoresShield) null else super.getDamageLocation()

        override fun answerProjectileOnce() {
            projectileOnce = true
        }

        override fun isProjectile(): Boolean = projectileOnce.also { projectileOnce = false } || super.isProjectile()

        override fun isCreativePlayer(): Boolean = ignoreInvulnerability || super.isCreativePlayer()

        override fun getHungerDamage(): Float = HUNGER_DAMAGE

        override fun getDeathMessage(entityLivingBaseIn: EntityLivingBase): ITextComponent =
            deathMessage(entityLivingBaseIn, trueSource ?: immediateSource)
    }

    private class Direct(type: String, owner: Entity, private val ignoreInvulnerability: Boolean) : EntityDamageSource(type, owner), Bullet {
        override var ignoresShield: Boolean = false

        override fun answerProjectileOnce(): Unit = Unit

        override fun getDamageLocation(): Vec3d? = if (ignoresShield) null else super.getDamageLocation()

        override fun isCreativePlayer(): Boolean = ignoreInvulnerability || super.isCreativePlayer()

        override fun getHungerDamage(): Float = HUNGER_DAMAGE

        override fun getDeathMessage(entityLivingBaseIn: EntityLivingBase): ITextComponent =
            deathMessage(entityLivingBaseIn, trueSource)
    }
}
