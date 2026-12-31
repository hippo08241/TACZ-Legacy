package com.tacz.legacy.common.entity

import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.util.DamageSource
import net.minecraft.util.EntityDamageSource
import net.minecraft.util.EntityDamageSourceIndirect
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.ITextComponent
import net.minecraft.util.text.TextComponentTranslation

/**
 * 子弹伤害源。
 *
 * 伤害类型名按弹药区分（`tacz_bullet_<弹药 ID>`），以兼容 SRP 等按伤害类型名做伤害适应的模组；
 * 死亡信息则统一使用上游的 `death.attack.tacz.bullet`（按类型名拼出的键没有翻译）。
 * 与上游 tacz:bullet 伤害类型一致：不算作弹射物伤害（弹射物保护不减免），饥饿消耗 0.05。
 */
internal object BulletDamageSources {
    internal const val DEATH_MESSAGE_KEY: String = "death.attack.tacz.bullet"
    /** 每种弹药有自己的伤害类型名（SRP 按名称适应伤害），都以此开头 */
    internal const val TYPE_PREFIX: String = "tacz_bullet_"
    private const val HUNGER_DAMAGE: Float = 0.05f

    internal fun damageTypeFor(ammoId: ResourceLocation): String =
        "$TYPE_PREFIX${ammoId.namespace}_${ammoId.path}".replace(Regex("[^a-zA-Z0-9_]"), "_")

    /**
     * @param directFromOwner 为 true 时以射手作为直接伤害来源（给会躲避间接伤害的实体，例如 1.12 的末影人）
     * @param ignoreInvulnerability 为 true 时与虚空伤害一样无视无敌状态、创造模式和不死图腾（上游 tacz:bullet_void）
     */
    internal fun create(
        ammoId: ResourceLocation,
        bullet: Entity,
        owner: Entity?,
        ignoreArmor: Boolean,
        directFromOwner: Boolean,
        ignoreInvulnerability: Boolean = false,
    ): DamageSource {
        val type = damageTypeFor(ammoId)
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

    // 实体的无敌标记只放过虚空伤害（按对象比较）和创造模式玩家的伤害，所以无视无敌时让 isCreativePlayer 返回 true

    private class Indirect(type: String, bullet: Entity, owner: Entity?, private val ignoreInvulnerability: Boolean) :
        EntityDamageSourceIndirect(type, bullet, owner) {
        override fun isCreativePlayer(): Boolean = ignoreInvulnerability || super.isCreativePlayer()

        override fun getHungerDamage(): Float = HUNGER_DAMAGE

        override fun getDeathMessage(entityLivingBaseIn: EntityLivingBase): ITextComponent =
            deathMessage(entityLivingBaseIn, trueSource ?: immediateSource)
    }

    private class Direct(type: String, owner: Entity, private val ignoreInvulnerability: Boolean) : EntityDamageSource(type, owner) {
        override fun isCreativePlayer(): Boolean = ignoreInvulnerability || super.isCreativePlayer()

        override fun getHungerDamage(): Float = HUNGER_DAMAGE

        override fun getDeathMessage(entityLivingBaseIn: EntityLivingBase): ITextComponent =
            deathMessage(entityLivingBaseIn, trueSource)
    }
}
