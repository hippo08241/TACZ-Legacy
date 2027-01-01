package com.tacz.legacy.common.resource

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.tacz.legacy.addon.durability.GunDurability
import com.tacz.legacy.addon.tweaks.GunValue
import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.api.modifier.Modifier
import com.tacz.legacy.api.modifier.ParameterizedCachePair
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.entity.BulletHitboxHelper
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.apache.commons.math3.analysis.interpolation.SplineInterpolator
import org.apache.commons.math3.analysis.polynomials.PolynomialSplineFunction
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

internal object TACZGunPropertyResolver {
    internal data class FireModeAdjust(
        val damage: Float = 0f,
        val rpm: Int = 0,
        val ammoSpeed: Float = 0f,
        val knockback: Float = 0f,
        val armorIgnore: Float = 0f,
        val headShot: Float = 0f,
        val aimInaccuracy: Float = 0f,
        val otherInaccuracy: Float = 0f,
    )

    internal data class RecoilFunctions(
        val pitch: PolynomialSplineFunction?,
        val yaw: PolynomialSplineFunction?,
    )

    private val SLUG_TAG: ResourceLocation = ResourceLocation("tacz", "intrinsic/slug")
    private val RECOIL_SPLINE_INTERPOLATOR = SplineInterpolator()

    /**
     * 参与数值计算的配件：只算实际装上的配件。
     * 内置配件（builtin_attachments 的 display_attachment）只有外观效果，数据不生效（上游 AttachmentDataUtils）。
     */
    internal fun collectAttachmentIds(stack: ItemStack, iGun: IGun): List<ResourceLocation> {
        return AttachmentType.values().mapNotNull { type ->
            if (type == AttachmentType.NONE) {
                return@mapNotNull null
            }
            iGun.getAttachmentId(stack, type).takeIf { it != DefaultAssets.EMPTY_ATTACHMENT_ID }
        }
    }

    /** 物品提示里显示的数值（上游 AttachmentDataUtils 的 *WithAttachment 系列，含开火模式调整、配件、基础倍率配置）。 */
    internal data class TooltipStats(
        val damage: Double,
        val bulletAmount: Int,
        /** 显示爆炸伤害时为倍率后的爆炸伤害，否则为 null */
        val explosionDamage: Double?,
        val armorIgnore: Double,
        val headShotMultiplier: Double,
        val weight: Double,
    )

    internal fun resolveTooltipStats(stack: ItemStack, iGun: IGun, gunData: GunCombatData): TooltipStats {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val gunId = iGun.getGunId(stack)
        val gunEntry = snapshot.guns[gunId]
        val adjust = gunEntry?.data?.raw?.let { parseFireModeAdjust(it, iGun.getFireMode(stack)) } ?: FireModeAdjust()
        val attachmentIds = collectAttachmentIds(stack, iGun)
        val config = LegacyConfigManager.server
        val bullet = gunData.bulletData
        val extra = bullet.extraDamageData

        // 上游：有距离衰减表时取第一档伤害，否则取子弹伤害；再加开火模式调整、乘基础倍率、套配件修改器
        val damageBase = Tweaks.eval(
            GunValue.DAMAGE, (adjust.damage + (extra?.damageAdjust?.firstOrNull()?.damage ?: bullet.damage)) * config.damageBaseMultiplier,
        )
        val damage = TACZAttachmentModifierRegistry.evalNumeric(collectNumericModifiers(snapshot, gunId, attachmentIds, "damage"), damageBase)

        // 上游：没有 extra_damage 时直接显示 0% 穿甲、100% 爆头（不套修改器）
        val armorIgnore: Double
        val headShot: Double
        if (extra == null) {
            armorIgnore = 0.0
            headShot = 1.0
        } else {
            val armorBase = Tweaks.eval(GunValue.ARMOR_IGNORE, (extra.armorIgnore + adjust.armorIgnore) * config.armorIgnoreBaseMultiplier)
            armorIgnore = TACZAttachmentModifierRegistry.evalNumeric(collectNumericModifiers(snapshot, gunId, attachmentIds, "armor_ignore"), armorBase)
            val headShotBase = Tweaks.eval(GunValue.HEADSHOT, (extra.headShotMultiplier + adjust.headShot) * config.headShotBaseMultiplier)
            headShot = TACZAttachmentModifierRegistry.evalNumeric(collectNumericModifiers(snapshot, gunId, attachmentIds, "head_shot"), headShotBase)
        }

        val weight = TACZAttachmentModifierRegistry.evalNumeric(
            collectNumericModifiers(snapshot, gunId, attachmentIds, "weight_modifier"),
            (gunEntry?.data?.weight ?: 0f).toDouble(),
        )

        val explosion = bullet.explosionData
        val explosionEnabled = explosion != null && (explosion.explode || attachmentIds.any { attachmentId ->
            val value = snapshot.attachmentDataFor(gunId, attachmentId)?.modifiers?.get("explosion")?.getValue() as? JsonElement
            value?.takeIf(JsonElement::isJsonObject)?.asJsonObject?.get("explode")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
        })
        return TooltipStats(
            damage = damage,
            bulletAmount = resolveBulletAmount(stack, iGun, gunData),
            explosionDamage = if (explosionEnabled) explosion!!.damage * config.damageBaseMultiplier else null,
            armorIgnore = armorIgnore.coerceIn(0.0, 1.0),
            headShotMultiplier = headShot,
            weight = weight,
        )
    }

    internal fun resolveBulletAmount(stack: ItemStack, iGun: IGun, gunData: GunCombatData): Int {
        val extendedMagId = iGun.getAttachmentId(stack, AttachmentType.EXTENDED_MAG)
        return if (matchesAttachmentTag(extendedMagId, SLUG_TAG)) {
            1
        } else {
            gunData.bulletData.bulletAmount.coerceAtLeast(1)
        }
    }

    internal fun resolveInaccuracyProfile(stack: ItemStack, iGun: IGun): Map<String, Float> {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val gunId = iGun.getGunId(stack)
        val raw = snapshot.guns[gunId]?.data?.raw ?: return DEFAULT_INACCURACY
        val adjust = parseFireModeAdjust(raw, iGun.getFireMode(stack))
        val defaults = parseInaccuracyDefaults(raw, adjust)
        val modifiers = collectInaccuracyModifiers(snapshot, gunId, collectAttachmentIds(stack, iGun))
        return TACZAttachmentModifierRegistry.evalInaccuracy(modifiers, defaults)
    }

    /** 当前姿态下的散布：缓存里的各状态散布（开火模式 + 配件）× 过热散布系数，与上游 shootOnce 一致。 */
    internal fun resolveInaccuracy(
        shooter: EntityLivingBase,
        props: GunPropertyCache,
        stack: ItemStack,
        iGun: IGun,
        gunData: GunCombatData,
        heatMax: Float = gunData.heatMax,
    ): Float {
        val base = if (Tweaks.isOn { betterInaccuracy }) {
            combinedInaccuracy(props.inaccuracy, activeStates(shooter))
        } else {
            props.inaccuracy[resolveInaccuracyStateKey(shooter)] ?: props.inaccuracy[INACCURACY_STAND] ?: 0f
        }
        val heatMultiplier = resolveHeatInaccuracyMultiplier(stack, iGun, gunData, heatMax)
        return (base * heatMultiplier).coerceAtLeast(0f)
    }

    /** [heatMax] 可以由脚本修改（modify_property 的 max_heat） */
    internal fun resolveHeatInaccuracyMultiplier(stack: ItemStack, iGun: IGun, gunData: GunCombatData, heatMax: Float = gunData.heatMax): Float {
        if (!gunData.hasHeatData || heatMax <= 0f) {
            return 1f
        }
        val heatPercentage = (iGun.getHeatAmount(stack) / heatMax).coerceIn(0f, 1f)
        return lerp(gunData.heatMinInaccuracy, gunData.heatMaxInaccuracy, heatPercentage)
    }

    internal fun resolveHeatRpmModifier(stack: ItemStack, iGun: IGun, gunData: GunCombatData): Float {
        if (!gunData.hasHeatData || gunData.heatMax <= 0f) {
            return 1f
        }
        val heatPercentage = (iGun.getHeatAmount(stack) / gunData.heatMax).coerceIn(0f, 1f)
        return lerp(gunData.heatMinRpmModifier, gunData.heatMaxRpmModifier, heatPercentage)
    }

    internal fun resolveCameraRecoil(
        stack: ItemStack,
        iGun: IGun,
        gunData: GunCombatData,
        aimingProgress: Float,
        isCrawling: Boolean,
    ): RecoilFunctions? {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val gunId = iGun.getGunId(stack)
        val raw = snapshot.guns[gunId]?.data?.raw ?: return null
        val recoilObject = raw.jsonObject("recoil") ?: return null
        val recoilDefaults = parseRecoilDefaults(raw)
        val recoilModifiers = collectRecoilModifiers(snapshot, gunId, collectAttachmentIds(stack, iGun))
        val recoilCache = TACZAttachmentModifierRegistry.evalRecoil(recoilModifiers, recoilDefaults.first, recoilDefaults.second)
        val zoom = iGun.getAimingZoom(stack).coerceAtLeast(1f)
        val aimDenominator = min(sqrt(zoom), 1.5f)
        var aimingRecoilModifier = 1f - aimingProgress + aimingProgress / aimDenominator
        if (isCrawling) {
            aimingRecoilModifier *= gunData.crawlRecoilMultiplier
        }
        val wear = GunDurability.recoilMultiplier(stack, iGun)

        /** 附加内容对每个关键帧的修改（上游 CameraSetupEventMixin）：全部 → 趴下 → 按开镜进度混合的瞄准 */
        fun tweaked(all: GunValue, crawl: GunValue, aim: GunValue): (Double) -> Double = { value ->
            var recoil = Tweaks.eval(all, abs(value))
            if (isCrawling) recoil = Tweaks.eval(crawl, recoil)
            recoil += (Tweaks.eval(aim, recoil) - recoil) * aimingProgress
            if (value < 0) -recoil else recoil
        }

        val pitchModifier = recoilCache.left().eval(aimingRecoilModifier.toDouble()).toFloat() * wear
        val yawModifier = recoilCache.right().eval(aimingRecoilModifier.toDouble()).toFloat() * wear
        val pitchSpline = buildRecoilSpline(recoilObject.getAsJsonArray("pitch"), pitchModifier, tweaked(GunValue.VERTICAL_RECOIL, GunValue.CRAWL_VERTICAL_RECOIL, GunValue.AIM_VERTICAL_RECOIL))
        val yawSpline = buildRecoilSpline(recoilObject.getAsJsonArray("yaw"), yawModifier, tweaked(GunValue.HORIZONTAL_RECOIL, GunValue.CRAWL_HORIZONTAL_RECOIL, GunValue.AIM_HORIZONTAL_RECOIL))
        if (pitchSpline == null && yawSpline == null) {
            return null
        }
        return RecoilFunctions(pitch = pitchSpline, yaw = yawSpline)
    }

    internal fun matchesAttachmentTag(
        attachmentId: ResourceLocation,
        tagId: ResourceLocation,
        snapshot: TACZRuntimeSnapshot = TACZGunPackRuntimeRegistry.getSnapshot(),
    ): Boolean {
        if (attachmentId == DefaultAssets.EMPTY_ATTACHMENT_ID) {
            return false
        }
        return matchesAttachmentEntries(snapshot, snapshot.attachmentTags[tagId] ?: return false, attachmentId, mutableSetOf())
    }

    /**
     * 汇总已装配件对某个数值属性（ads、rpm、damage 等）的修改器。
     * 配件数据按 [TACZRuntimeSnapshot.attachmentDataFor] 取，枪的 exclusive_attachments 优先。
     */
    internal fun collectNumericModifiers(
        snapshot: TACZRuntimeSnapshot,
        gunId: ResourceLocation,
        attachmentIds: List<ResourceLocation>,
        key: String,
    ): List<Modifier> = attachmentIds.mapNotNull { attachmentId ->
        snapshot.attachmentDataFor(gunId, attachmentId)?.modifiers?.get(key)?.getValue() as? Modifier
    }

    internal fun collectInaccuracyModifiers(
        snapshot: TACZRuntimeSnapshot,
        gunId: ResourceLocation,
        attachmentIds: List<ResourceLocation>,
    ): List<Map<String, Modifier>> = attachmentIds.mapNotNull { attachmentId ->
        @Suppress("UNCHECKED_CAST")
        snapshot.attachmentDataFor(gunId, attachmentId)?.modifiers?.get("inaccuracy")?.getValue() as? Map<String, Modifier>
    }

    internal fun collectRecoilModifiers(
        snapshot: TACZRuntimeSnapshot,
        gunId: ResourceLocation,
        attachmentIds: List<ResourceLocation>,
    ): List<TACZRecoilModifierValue> = attachmentIds.mapNotNull { attachmentId ->
        snapshot.attachmentDataFor(gunId, attachmentId)?.modifiers?.get("recoil")?.getValue() as? TACZRecoilModifierValue
    }

    internal fun parseRecoilDefaults(raw: JsonObject): Pair<Float, Float> {
        val recoilObject = raw.jsonObject("recoil") ?: return 0f to 0f
        return curveMagnitude(recoilObject.getAsJsonArray("pitch")) to curveMagnitude(recoilObject.getAsJsonArray("yaw"))
    }

    /** 上游 InaccuracyType.getInaccuracyType */
    private fun resolveInaccuracyStateKey(shooter: EntityLivingBase): String {
        // UseHipFireInaccuracyWhileAirborne：离地时只用移动 / 站立散布
        if (!shooter.onGround && LegacyConfigManager.server.useHipFireInaccuracyWhileAirborne) {
            return if (isMoving(shooter)) INACCURACY_MOVE else INACCURACY_STAND
        }
        val operator = IGunOperator.fromLivingEntity(shooter)
        if (operator.getSynAimingProgress() == 1.0f) {
            return INACCURACY_AIM
        }
        if (operator.getDataHolder().isCrawling) {
            return INACCURACY_LIE
        }
        if (shooter.isSneaking || isTilting(shooter)) {
            return INACCURACY_SNEAK
        }
        if (isMoving(shooter)) {
            return INACCURACY_MOVE
        }
        return INACCURACY_STAND
    }

    /** 附加内容：倾斜着枪时按潜行的散布计算 */
    private fun isTilting(shooter: EntityLivingBase): Boolean =
        Tweaks.isOn { betterGunTilt } && IGunOperator.fromLivingEntity(shooter).getDataHolder().isTilting

    /** 附加内容 BetterInaccuracy：同时处于的全部状态；倾斜算作再一次潜行 */
    private fun activeStates(shooter: EntityLivingBase): List<String> {
        val operator = IGunOperator.fromLivingEntity(shooter)
        val crawling = operator.getDataHolder().isCrawling
        return listOfNotNull(
            INACCURACY_MOVE.takeIf { isMoving(shooter) },
            INACCURACY_SNEAK.takeIf { shooter.isSneaking && !crawling },
            INACCURACY_LIE.takeIf { crawling },
            INACCURACY_AIM.takeIf { operator.getSynAimingProgress() >= 1f },
            INACCURACY_SNEAK.takeIf { isTilting(shooter) },
        )
    }

    /** 站立的散布乘以每个状态相对站立的比例；站立散布为 0 时改为相加（上游 TaCZTweaks.getBetterInaccuracy） */
    internal fun combinedInaccuracy(inaccuracy: Map<String, Float>, states: List<String>): Float {
        val stand = inaccuracy[INACCURACY_STAND] ?: 0f
        return states.fold(stand) { value, state ->
            val own = inaccuracy[state] ?: stand
            if (stand > 0f) value * (own / stand) else value + own
        }
    }

    /**
     * 上游 isMove：服务端玩家用每 tick 记录的位置差（服务端玩家的 motion 基本是 0，原来走路时也一直按站立散布），
     * 其他生物用行走距离的变化；客户端的本地玩家 motion 是准确的。
     */
    private fun isMoving(shooter: EntityLivingBase): Boolean {
        val distance = when (shooter) {
            is EntityPlayerMP -> BulletHitboxHelper.currentVelocity(shooter).length()
            is EntityPlayer -> sqrt(shooter.motionX * shooter.motionX + shooter.motionZ * shooter.motionZ)
            else -> abs(shooter.distanceWalkedModified - shooter.prevDistanceWalkedModified).toDouble()
        }
        return distance > 0.05
    }

    private fun matchesAttachmentEntries(
        snapshot: TACZRuntimeSnapshot,
        entries: Set<String>,
        attachmentId: ResourceLocation,
        visitedTags: MutableSet<ResourceLocation>,
    ): Boolean {
        entries.forEach { value ->
            if (value.startsWith(TAG_PREFIX)) {
                val nestedTagId = runCatching { ResourceLocation(value.substring(TAG_PREFIX.length)) }.getOrNull() ?: return@forEach
                if (!visitedTags.add(nestedTagId)) {
                    return@forEach
                }
                val nestedEntries = snapshot.attachmentTags[nestedTagId] ?: return@forEach
                if (matchesAttachmentEntries(snapshot, nestedEntries, attachmentId, visitedTags)) {
                    return true
                }
                return@forEach
            }
            val targetId = runCatching { ResourceLocation(value) }.getOrNull() ?: return@forEach
            if (targetId == attachmentId) {
                return true
            }
        }
        return false
    }

    internal fun parseFireModeAdjust(raw: JsonObject, fireMode: FireMode): FireModeAdjust {
        val modeKey = when (fireMode) {
            FireMode.AUTO -> "auto"
            FireMode.SEMI -> "semi"
            FireMode.BURST -> "burst"
            FireMode.UNKNOWN -> return FireModeAdjust()
        }
        val adjustObject = raw.jsonObject("fire_mode_adjust")?.jsonObject(modeKey) ?: return FireModeAdjust()
        return FireModeAdjust(
            damage = adjustObject.floatValue("damage"),
            rpm = adjustObject.intValue("rpm"),
            ammoSpeed = adjustObject.floatValue("speed"),
            knockback = adjustObject.floatValue("knockback"),
            armorIgnore = adjustObject.floatValue("armor_ignore"),
            headShot = adjustObject.floatValue("head_shot_multiplier"),
            aimInaccuracy = adjustObject.floatValue("aim_inaccuracy"),
            otherInaccuracy = adjustObject.floatValue("other_inaccuracy"),
        )
    }

    internal fun parseInaccuracyDefaults(raw: JsonObject, adjust: FireModeAdjust): Map<String, Float> {
        // 与上游 CommonGunIndex.checkInaccuracy 一致：缺失的状态逐项用默认表补齐
        val inaccuracy = raw.jsonObject("inaccuracy")
        fun base(key: String, adjustment: Float, tweak: GunValue): Float {
            val value = ((inaccuracy?.floatOrNull(key) ?: DEFAULT_INACCURACY.getValue(key)) + adjustment).coerceAtLeast(0f)
            return Tweaks.eval(tweak, Tweaks.eval(GunValue.INACCURACY, value))
        }
        return linkedMapOf(
            INACCURACY_STAND to base(INACCURACY_STAND, adjust.otherInaccuracy, GunValue.STAND_INACCURACY),
            INACCURACY_MOVE to base(INACCURACY_MOVE, adjust.otherInaccuracy, GunValue.MOVE_INACCURACY),
            INACCURACY_SNEAK to base(INACCURACY_SNEAK, adjust.otherInaccuracy, GunValue.SNEAK_INACCURACY),
            INACCURACY_LIE to base(INACCURACY_LIE, adjust.otherInaccuracy, GunValue.CRAWL_INACCURACY),
            INACCURACY_AIM to base(INACCURACY_AIM, adjust.aimInaccuracy, GunValue.AIM_INACCURACY),
        )
    }

    /** 读取反冲关键帧并按时间排序（上游 checkRecoil 会 Arrays.sort）。 */
    private fun parseRecoilFrames(curve: JsonArray?): List<RecoilKeyFrame> {
        return curve
            ?.mapNotNull { element ->
                val frame = element.takeIf(JsonElement::isJsonObject)?.asJsonObject ?: return@mapNotNull null
                val time = frame.get("time")?.takeIf { !it.isJsonNull }?.asDouble ?: return@mapNotNull null
                val values = frame.getAsJsonArray("value")?.mapNotNull { value -> runCatching { value.asDouble }.getOrNull() }.orEmpty()
                if (values.size < 2) {
                    return@mapNotNull null
                }
                RecoilKeyFrame(time = time, min = values[0], max = values[1])
            }
            ?.sortedBy(RecoilKeyFrame::time)
            .orEmpty()
    }

    /** 上游 RecoilModifier.getMaxInGunRecoilKeyFrame：取时间最早的关键帧的最大绝对值。 */
    private fun curveMagnitude(curve: JsonArray?): Float {
        val first = parseRecoilFrames(curve).firstOrNull() ?: return 0f
        return maxOf(abs(first.min), abs(first.max)).toFloat()
    }

    private fun buildRecoilSpline(curve: JsonArray?, modifier: Float, tweak: (Double) -> Double): PolynomialSplineFunction? {
        val frames = parseRecoilFrames(curve)
        if (frames.isEmpty()) {
            return null
        }
        val times = DoubleArray(frames.size + 1)
        val values = DoubleArray(frames.size + 1)
        times[0] = 0.0
        values[0] = 0.0
        frames.forEachIndexed { index, frame ->
            times[index + 1] = frame.time * 1000.0 + 30.0
            values[index + 1] = tweak((frame.min + Math.random() * (frame.max - frame.min)) * modifier)
        }
        // 关键帧过少或时间重复时样条插值会抛异常；此时放弃这次相机后坐力，而不是让射击流程崩溃
        return runCatching { RECOIL_SPLINE_INTERPOLATOR.interpolate(times, values) }.getOrNull()
    }

    private fun lerp(start: Float, end: Float, progress: Float): Float {
        return start + (end - start) * progress.coerceIn(0f, 1f)
    }

    private data class RecoilKeyFrame(
        val time: Double,
        val min: Double,
        val max: Double,
    )

    private const val TAG_PREFIX: String = "#"
    private const val INACCURACY_STAND: String = "stand"
    private const val INACCURACY_MOVE: String = "move"
    private const val INACCURACY_SNEAK: String = "sneak"
    private const val INACCURACY_LIE: String = "lie"
    private const val INACCURACY_AIM: String = "aim"

    private val DEFAULT_INACCURACY: Map<String, Float> = linkedMapOf(
        INACCURACY_STAND to 5f,
        INACCURACY_MOVE to 5.75f,
        INACCURACY_SNEAK to 3.5f,
        INACCURACY_LIE to 2.5f,
        INACCURACY_AIM to 0.15f,
    )
}

private fun JsonObject.jsonObject(key: String): JsonObject? =
    get(key)?.takeIf(JsonElement::isJsonObject)?.asJsonObject

private fun JsonObject.floatValue(key: String): Float =
    get(key)?.takeIf { !it.isJsonNull }?.asFloat ?: 0f

private fun JsonObject.floatOrNull(key: String): Float? =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asFloat

private fun JsonObject.intValue(key: String): Int =
    get(key)?.takeIf { !it.isJsonNull }?.asInt ?: 0