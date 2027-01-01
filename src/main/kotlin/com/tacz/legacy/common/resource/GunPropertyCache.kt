package com.tacz.legacy.common.resource

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.tacz.legacy.addon.durability.GunDurability
import com.tacz.legacy.addon.tweaks.GunValue
import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.api.modifier.Modifier
import com.tacz.legacy.api.modifier.ModifierEvaluator
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation

/**
 * 枪械在当前开火模式与已装配件下的最终数值，对应上游 AttachmentCacheProperty。
 *
 * 上游在切枪、改装、切换开火模式时重新计算并存到射手身上；这里按
 * (运行时数据, 枪 ID, 开火模式, 已装配件) 记忆计算结果，客户端和服务端都能直接取到同一份数值，
 * 不需要逐个处理所有“配件发生变化”的入口。
 *
 * 每一项的初始值与计算方式都与上游对应的 IAttachmentModifier.initCache / eval 一致。
 */
internal data class GunPropertyCache(
    /** 开火模式调整后再经配件修改的射速（未限幅、未乘过热系数），上游 RpmModifier */
    val rpm: Int,
    /** 开镜时间（秒），上游 AdsModifier */
    val aimTimeS: Float,
    /** 子弹速度（未乘全局倍率），上游 AmmoSpeedModifier */
    val ammoSpeed: Float,
    /** 距离—伤害表，已乘 DamageBaseMultiplier，上游 DamageModifier */
    val damage: List<DistanceDamagePoint>,
    /** 第一档伤害的生效距离，上游 EffectiveRangeModifier */
    val effectiveRange: Float,
    val armorIgnore: Float,
    val headShotMultiplier: Float,
    val knockback: Float,
    val pierce: Int,
    /** 不爆炸时也有数值，脚本可以打开爆炸，上游 ExplosionModifier */
    val explosionValues: ExplosionData,
    val igniteEntity: Boolean,
    val igniteBlock: Boolean,
    /** 各状态散布（stand / move / sneak / lie / aim），上游 InaccuracyModifier */
    val inaccuracy: Map<String, Float>,
    /** 枪声传播距离与是否使用消音音效，上游 SilenceModifier */
    val soundDistance: Int,
    val useSilenceSound: Boolean,
    val weight: Float,
    val moveSpeed: MoveSpeedValues,
    /** 开火时推动射手的力度，null 表示不推动，上游 RecoilPushModifier（配件的值直接替换） */
    val recoilPush: RecoilPushData? = null,
) {
    /** null 表示不爆炸 */
    val explosion: ExplosionData? get() = explosionValues.takeIf(ExplosionData::explode)

    internal data class MoveSpeedValues(val base: Float, val aim: Float, val reload: Float)

    /** 上游 GunRecoilPushData */
    internal data class RecoilPushData(
        val groundStrength: Double = 0.0,
        val airStrength: Double = 0.0,
        val sneakStrength: Double? = null,
        val crawlStrength: Double? = null,
        val perProjectile: Boolean = false,
        val projectileMultiplier: Double = 1.0,
    ) {
        fun finalStrength(onGround: Boolean, sneaking: Boolean, crawling: Boolean, bulletAmount: Int): Double {
            var strength = when {
                !onGround -> clamp(airStrength)
                crawling -> clamp(crawlStrength ?: groundStrength)
                sneaking -> clamp(sneakStrength ?: groundStrength)
                else -> clamp(groundStrength)
            }
            if (perProjectile) {
                strength *= bulletAmount.coerceAtLeast(1) * projectileMultiplier.coerceAtLeast(0.0)
            }
            return clamp(strength)
        }

        companion object {
            private const val MAX_STRENGTH = 4.0

            private fun clamp(value: Double): Double = value.coerceIn(0.0, MAX_STRENGTH)

            fun fromJson(element: JsonElement?): RecoilPushData? {
                val obj = element?.takeIf(JsonElement::isJsonObject)?.asJsonObject ?: return null
                fun double(key: String): Double? = obj.get(key)?.takeIf { it.isJsonPrimitive }?.asDouble
                return RecoilPushData(
                    groundStrength = double("ground_strength") ?: 0.0,
                    airStrength = double("air_strength") ?: 0.0,
                    sneakStrength = double("sneak_strength"),
                    crawlStrength = double("crawl_strength"),
                    perProjectile = obj.get("per_projectile")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
                    projectileMultiplier = double("projectile_multiplier") ?: 1.0,
                )
            }
        }
    }

    /** 射击间隔（毫秒），与上游 GunData.getShootInterval 一致：射速限制在 1..1200，再乘过热射速系数。 */
    fun shootIntervalMs(heatRpmModifier: Float): Long {
        val rpm = (rpm.coerceIn(1, 1200) * heatRpmModifier).toInt().coerceAtLeast(1)
        return 60_000L / rpm
    }

    /** 每 tick 速度（方块/tick），与上游 shootOnce 一致：速度 × 全局倍率 / 20。 */
    fun processedSpeed(ammoSpeed: Float = this.ammoSpeed): Float =
        (ammoSpeed * LegacyConfigManager.common.globalBulletSpeedModifier.toFloat() / 20f).coerceAtLeast(0f)

    internal companion object {
        private data class Key(
            val gunId: ResourceLocation,
            val fireMode: FireMode,
            val attachmentIds: List<ResourceLocation>,
            val config: ConfigStamp,
        )

        /** 会影响结果的设置 */
        private data class ConfigStamp(
            val damage: Double,
            val armorIgnore: Double,
            val headShot: Double,
            val soundDistance: Int,
            val tweaks: Int,
        )

        private val cache = SnapshotScopedCache<Key, GunPropertyCache>()

        /** 上游 ExplosionModifier.initCache：子弹本身不爆炸时的基础值（爆炸由配件开启时使用）。 */
        private val DEFAULT_EXPLOSION = ExplosionData(explode = false, radius = 0.5f, damage = 2f, knockback = false, destroyBlock = false, delay = 30f)

        /**
         * 非点射模式的射击间隔（毫秒），与上游 GunData.getShootInterval 一致：配件修正后的射速限制在 1..1200，
         * 有过热数据时再乘过热射速系数。取不到缓存时退回到枪的原始射速。
         */
        fun shootIntervalMs(stack: ItemStack, iGun: IGun, gunId: ResourceLocation, gunData: GunCombatData): Long {
            val heatRpm = TACZGunPropertyResolver.resolveHeatRpmModifier(stack, iGun, gunData)
            val props = of(stack, iGun, gunId, gunData) ?: return if (gunData.roundsPerMinute > 0) 60_000L / gunData.roundsPerMinute else 0L
            return props.shootIntervalMs(heatRpm)
        }

        fun of(stack: ItemStack): GunPropertyCache? {
            val iGun = stack.item as? IGun ?: return null
            val gunId = iGun.getGunId(stack)
            val gunData = GunDataAccessor.getGunData(gunId) ?: return null
            return of(stack, iGun, gunId, gunData)
        }

        fun of(stack: ItemStack, iGun: IGun, gunId: ResourceLocation, gunData: GunCombatData): GunPropertyCache? {
            val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
            val raw = snapshot.guns[gunId]?.data?.raw ?: return null
            val fireMode = iGun.getFireMode(stack)
            val attachmentIds = TACZGunPropertyResolver.collectAttachmentIds(stack, iGun)
            val config = LegacyConfigManager.server
            val configStamp = ConfigStamp(
                config.damageBaseMultiplier, config.armorIgnoreBaseMultiplier, config.headShotBaseMultiplier,
                LegacyConfigManager.common.defaultGunFireSoundDistance, Tweaks.revision,
            )
            val props = cache.get(snapshot, Key(gunId, fireMode, attachmentIds, configStamp)) {
                compute(snapshot, raw, gunId, gunData, fireMode, attachmentIds)
            }
            return GunDurability.applyWear(props, stack, iGun, gunId)
        }

        internal fun compute(
            snapshot: TACZRuntimeSnapshot,
            raw: JsonObject,
            gunId: ResourceLocation,
            gunData: GunCombatData,
            fireMode: FireMode,
            attachmentIds: List<ResourceLocation>,
        ): GunPropertyCache {
            val adjust = TACZGunPropertyResolver.parseFireModeAdjust(raw, fireMode)
            val bullet = gunData.bulletData
            val extra = bullet.extraDamageData
            val config = LegacyConfigManager.server
            val modifiers = attachmentIds.mapNotNull { snapshot.attachmentDataFor(gunId, it)?.modifiers }

            fun numeric(key: String): List<Modifier> = modifiers.mapNotNull { it[key]?.getValue() as? Modifier }
            fun eval(key: String, base: Double): Double {
                val list = numeric(key)
                return if (list.isEmpty()) base else ModifierEvaluator.eval(list, base)
            }

            // 射速：上游 GunData.getRoundsPerMinute(fireMode)，调整后不大于 0 时取 300
            val baseRpm = (gunData.roundsPerMinute + adjust.rpm).let { if (it <= 0) 300 else it }
                .let { Tweaks.eval(GunValue.RPM, it.toDouble()).toInt() }
            val rpm = Math.round(eval("rpm", baseRpm.toDouble())).toInt()

            // 伤害表：有 damage_adjust 时逐档加开火模式调整，否则只有一档无限距离；都乘 DamageBaseMultiplier
            fun baseDamage(value: Float): Float =
                Tweaks.eval(GunValue.DAMAGE, (value + adjust.damage) * config.damageBaseMultiplier).toFloat()
            val baseDamage = extra?.damageAdjust?.takeIf { it.isNotEmpty() }?.map { DistanceDamagePoint(it.distance, baseDamage(it.damage)) }
                ?: listOf(DistanceDamagePoint(Int.MAX_VALUE.toFloat(), baseDamage(bullet.damage)))
            val damageModifiers = numeric("damage")
            val damage = if (damageModifiers.isEmpty()) baseDamage else baseDamage.map {
                DistanceDamagePoint(it.distance, ModifierEvaluator.eval(damageModifiers, it.damage.toDouble()).toFloat())
            }
            val effectiveRange = eval(
                "effective_range",
                extra?.damageAdjust?.firstOrNull()?.distance?.toDouble() ?: Int.MAX_VALUE.toDouble(),
            ).toFloat()

            // 穿甲：没有 extra_damage 时基础值为 0（上游初始值）。
            // 爆头：上游此时基础值也是 0，等于爆头不造成伤害，而物品提示显示 100%；这里按 1 处理，与提示一致
            val armorIgnore = eval(
                "armor_ignore",
                Tweaks.eval(GunValue.ARMOR_IGNORE, ((extra?.armorIgnore ?: 0f) + adjust.armorIgnore) * config.armorIgnoreBaseMultiplier),
            ).toFloat()
            val headShot = eval(
                "head_shot",
                Tweaks.eval(GunValue.HEADSHOT, ((extra?.headShotMultiplier ?: 1f) + adjust.headShot) * config.headShotBaseMultiplier),
            ).toFloat()
            val knockback = eval("knockback", (bullet.knockback + adjust.knockback).toDouble()).toFloat()
            val pierce = Math.round(eval("pierce", bullet.pierce.toDouble())).toInt()

            val explosionValues = resolveExplosion(bullet.explosionData, modifiers)

            // 点燃：任一来源为 true 即点燃
            val ignites = modifiers.mapNotNull { it["ignite"]?.getValue() as? TACZIgniteValue }
            val igniteEntity = bullet.igniteEntity || ignites.any { it.igniteEntity }
            val igniteBlock = bullet.igniteBlock || ignites.any { it.igniteBlock }

            val inaccuracy = TACZAttachmentModifierRegistry.evalInaccuracy(
                modifiers.mapNotNull {
                    @Suppress("UNCHECKED_CAST")
                    it["inaccuracy"]?.getValue() as? Map<String, Modifier>
                },
                TACZGunPropertyResolver.parseInaccuracyDefaults(raw, adjust),
            )

            val (soundDistance, useSilenceSound) = resolveSilence(modifiers)
            val weight = eval("weight_modifier", (snapshot.guns[gunId]?.data?.weight ?: 0f).toDouble()).toFloat()

            return GunPropertyCache(
                rpm = rpm,
                aimTimeS = eval("ads", Tweaks.eval(GunValue.AIM_TIME, gunData.aimTimeS.toDouble())).toFloat(),
                ammoSpeed = eval("ammo_speed", Tweaks.eval(GunValue.SPEED, (bullet.speed + adjust.ammoSpeed).toDouble())).toFloat(),
                damage = damage,
                effectiveRange = effectiveRange,
                armorIgnore = armorIgnore,
                headShotMultiplier = headShot,
                knockback = knockback,
                pierce = pierce,
                explosionValues = explosionValues,
                igniteEntity = igniteEntity,
                igniteBlock = igniteBlock,
                inaccuracy = inaccuracy,
                soundDistance = soundDistance,
                useSilenceSound = useSilenceSound,
                weight = weight,
                moveSpeed = resolveMoveSpeed(raw, modifiers),
                recoilPush = modifiers.mapNotNull { RecoilPushData.fromJson(it["recoil_push"]?.getValue() as? JsonElement) }
                    .lastOrNull() ?: RecoilPushData.fromJson(raw.get("recoil_push")),
            )
        }

        private fun resolveExplosion(base: ExplosionData?, modifiers: List<Map<String, com.tacz.legacy.api.modifier.JsonProperty<*>>>): ExplosionData {
            val start = base ?: DEFAULT_EXPLOSION
            val values = modifiers.mapNotNull { (it["explosion"]?.getValue() as? JsonElement)?.takeIf(JsonElement::isJsonObject)?.asJsonObject }
            val explode = start.explode || values.any { it.boolean("explode") }
            if (values.isEmpty() || !explode) {
                return start
            }
            fun modifiersOf(name: String): List<Modifier> = values.map { it.modifier(name) }
            return ExplosionData(
                explode = true,
                radius = ModifierEvaluator.eval(modifiersOf("radius"), start.radius.toDouble()).toFloat(),
                damage = ModifierEvaluator.eval(modifiersOf("damage"), start.damage.toDouble()).toFloat(),
                knockback = start.knockback || values.any { it.boolean("knockback") },
                destroyBlock = start.destroyBlock || values.any { it.boolean("destroy_block") },
                delay = ModifierEvaluator.eval(modifiersOf("delay"), start.delay.toDouble()).toFloat(),
            )
        }

        private fun resolveSilence(modifiers: List<Map<String, com.tacz.legacy.api.modifier.JsonProperty<*>>>): Pair<Int, Boolean> {
            val defaultDistance = LegacyConfigManager.common.defaultGunFireSoundDistance.coerceAtLeast(0)
            val values = modifiers.mapNotNull { (it["silence"]?.getValue() as? JsonElement)?.takeIf(JsonElement::isJsonObject)?.asJsonObject }
            if (values.isEmpty()) {
                return defaultDistance to false
            }
            val distanceModifiers = values.map { silence ->
                silence.get("distance")?.let { runCatching { TACZJson.GSON.fromJson(it, Modifier::class.java) }.getOrNull() }
                    ?: Modifier(addend = silence.float("distance_addend").toDouble())
            }
            val distance = Math.round(ModifierEvaluator.eval(distanceModifiers, defaultDistance.toDouble())).toInt()
            return distance to values.any { it.boolean("use_silence_sound") }
        }

        /**
         * 上游 ExtraMovementModifier：没有配件修改时直接用枪的 movement_speed；
         * 有配件时逐项相加，并且（与上游 MoveSpeed.of 相同）结果不低于 0。
         */
        private fun resolveMoveSpeed(raw: JsonObject, modifiers: List<Map<String, com.tacz.legacy.api.modifier.JsonProperty<*>>>): MoveSpeedValues {
            val gunSpeed = raw.get("movement_speed")?.takeIf(JsonElement::isJsonObject)?.asJsonObject
            val base = MoveSpeedValues(gunSpeed?.float("base") ?: 0f, gunSpeed?.float("aim") ?: 0f, gunSpeed?.float("reload") ?: 0f)
            val values = modifiers.mapNotNull { (it["movement_speed"]?.getValue() as? JsonElement)?.takeIf(JsonElement::isJsonObject)?.asJsonObject }
            if (values.isEmpty()) {
                return base
            }
            return MoveSpeedValues(
                base = (base.base + values.sumOf { it.float("base").toDouble() }.toFloat()).coerceAtLeast(0f),
                aim = (base.aim + values.sumOf { it.float("aim").toDouble() }.toFloat()).coerceAtLeast(0f),
                reload = (base.reload + values.sumOf { it.float("reload").toDouble() }.toFloat()).coerceAtLeast(0f),
            )
        }

        private fun JsonObject.boolean(name: String): Boolean =
            get(name)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrNull() } ?: false

        private fun JsonObject.float(name: String): Float =
            get(name)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asFloat }.getOrNull() } ?: 0f

        private fun JsonObject.modifier(name: String): Modifier =
            get(name)?.let { runCatching { TACZJson.GSON.fromJson(it, Modifier::class.java) }.getOrNull() } ?: Modifier()
    }
}
