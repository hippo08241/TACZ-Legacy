package com.tacz.legacy.client.gui

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.tacz.legacy.addon.tweaks.GunValue
import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.BoltType
import com.tacz.legacy.common.resource.GunCombatData
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.GunPropertyCache
import com.tacz.legacy.common.resource.TACZAttachmentModifierRegistry
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZGunPropertyResolver
import net.minecraft.client.resources.I18n
import net.minecraft.item.ItemStack
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * 改装界面属性图的数据（上游 GunPropertyDiagrams 与各 IAttachmentModifier.getPropertyDiagramsData）：
 * 白条是枪械原始数值，彩条与括号是已装配件带来的变化。行的顺序与上游修改器的注册顺序一致。
 */
internal object GunPropertyDiagrams {
    /** 白条/彩条的满条参考值、数值格式与增减方向 */
    internal enum class Property(
        val key: String,
        val reference: Double,
        val higherIsBetter: Boolean,
        private val valueFormat: String,
        private val deltaFormat: String,
        private val integer: Boolean = false,
        /** 上游对这些项把变化比例限制在 0..1，减少时只显示数字、不画红条 */
        val hidesNegativeBar: Boolean = false,
    ) {
        ADS("ads", 0.5, false, "%.2fs", "%.2f"),
        AMMO_SPEED("ammo_speed", 600.0, true, "%dm/s", "%d", integer = true),
        ARMOR_IGNORE("armor_ignore", 100.0, true, "%.1f%%", "%.1f%%", hidesNegativeBar = true),
        DAMAGE("damage", 50.0, true, "%.2f", "%.2f"),
        EFFECTIVE_RANGE("effective_range", 100.0, true, "%.1fm", "%.1f"),
        HEAD_SHOT("head_shot", 5.0, true, "x%.2f", "%.2f", hidesNegativeBar = true),
        HIPFIRE_INACCURACY("hipfire_inaccuracy", 10.0, false, "%.2f", "%.2f"),
        SNEAK_INACCURACY("sneak_inaccuracy", 10.0, false, "%.2f", "%.2f"),
        LIE_INACCURACY("lie_inaccuracy", 10.0, false, "%.2f", "%.2f"),
        AIM_ACCURACY("aim_inaccuracy", 100.0, true, "%.1f%%", "%.1f%%", hidesNegativeBar = true),
        KNOCKBACK("knockback", 1.0, true, "%.2f", "%.2f", hidesNegativeBar = true),
        PIERCE("pierce", 5.0, true, "%d", "%d", integer = true),
        RECOIL_PITCH("pitch", 5.0, false, "%.2f", "%.2f"),
        RECOIL_YAW("yaw", 5.0, false, "%.2f", "%.2f"),
        RPM("rpm", 1200.0, true, "%drpm", "%d", integer = true),
        WEIGHT("weight", 20.0, false, "%.2fkg", "%.2f"),
        ;

        val titleKey: String get() = if (this == RPM && perSecond) "gui.tacz.addon.tweaks.rps" else titleKey(key)

        fun formatValue(value: Double): String = format(if (this == RPM && perSecond) "%drps" else valueFormat, value)

        fun formatDelta(delta: Double): String = (if (delta > 0) "+" else "") + format(deltaFormat, delta)

        fun isImprovement(delta: Double): Boolean = (delta > 0) == higherIsBetter

        private fun format(pattern: String, value: Double): String =
            String.format(Locale.ROOT, pattern, if (integer) Math.round(value) else value)
    }

    internal data class Row(val property: Property, val base: Double, val modified: Double) {
        /** 浮点误差不算变化 */
        val delta: Double = (modified - base).let { if (abs(it) < EPSILON) 0.0 else it }

        val basePercent: Double get() = (base / reference()).coerceIn(0.0, 1.0)

        val deltaPercent: Double
            get() = min(delta / reference(), 1.0).let { if (property.hidesNegativeBar) it.coerceAtLeast(0.0) else it }

        val text: String
            get() {
                val value = property.formatValue(modified)
                if (delta == 0.0) {
                    return value
                }
                val color = if (property.isImprovement(delta)) "§a" else "§c"
                return "$value $color(${property.formatDelta(delta)})"
            }

        private fun reference(): Double = when {
            property == Property.AMMO_SPEED -> property.reference * globalSpeedModifier()
            property == Property.RPM && perSecond -> property.reference / SECONDS_PER_MINUTE
            else -> property.reference
        }
    }

    /** 界面上的一行：白条比例、变化比例（负数为减少）、变化是否有利 */
    internal data class Line(
        val titleKey: String,
        val basePercent: Double,
        val deltaPercent: Double,
        val improved: Boolean,
        val text: String,
    )

    /** 弹匣容量 + 跑射延迟之外的行数固定，与枪无关 */
    internal val ROW_COUNT: Int = Property.values().size

    /** 上游 getHidePropertyButtonYOffset */
    internal fun hideButtonY(): Int = 49 + ROW_COUNT * 10

    /** 从上到下的全部行：弹匣容量、跑射延迟、各修改器 */
    internal fun lines(stack: ItemStack): List<Line> {
        val iGun = IGun.getIGunOrNull(stack) ?: return emptyList()
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(stack)) ?: return emptyList()
        val sprintTime = gunData.sprintTimeS.toDouble()
        return buildList {
            add(ammoLine(stack, iGun, gunData))
            add(Line(titleKey("sprint_time"), (sprintTime / 0.5).coerceIn(0.0, 1.0), 0.0, true, String.format(Locale.ROOT, "%.2fs", sprintTime)))
            rows(stack).mapTo(this) { row ->
                Line(row.property.titleKey, row.basePercent, row.deltaPercent, row.property.isImprovement(row.delta), row.text)
            }
        }
    }

    private fun ammoLine(stack: ItemStack, iGun: IGun, gunData: GunCombatData): Line {
        if (iGun.useInventoryAmmo(stack)) {
            // 背包直读：满条 + INV
            return Line(AMMO_TITLE_KEY, 1.0, 0.0, true, "INV")
        }
        val barrel = if (iGun.hasBulletInBarrel(stack) && gunData.boltType != BoltType.OPEN_BOLT) 1 else 0
        val base = gunData.ammoAmount + barrel
        val added = (LegacyGunRefitRuntime.computeAmmoCapacity(stack) + barrel - base).coerceAtLeast(0)
        val text = if (added > 0) "$base §a(+$added)" else base.toString()
        return Line(AMMO_TITLE_KEY, (base / 100.0).coerceIn(0.0, 1.0), added / 100.0, true, text)
    }

    /** 配件提示用：换上候选配件前后有变化的项目（本移植特有的便利功能） */
    internal fun compare(current: ItemStack, preview: ItemStack): List<String> {
        val before = rows(current).associateBy(Row::property)
        val result = mutableListOf<String>()
        val ammoDelta = LegacyGunRefitRuntime.computeAmmoCapacity(preview) - LegacyGunRefitRuntime.computeAmmoCapacity(current)
        if (ammoDelta != 0) {
            result += (if (ammoDelta > 0) "§a" else "§c") + I18n.format(AMMO_TITLE_KEY) + (if (ammoDelta > 0) " +" else " ") + ammoDelta
        }
        for (row in rows(preview)) {
            val change = Row(row.property, before[row.property]?.modified ?: continue, row.modified)
            if (change.delta != 0.0) {
                result += (if (row.property.isImprovement(change.delta)) "§a" else "§c") +
                    I18n.format(row.property.titleKey) + " " + row.property.formatDelta(change.delta)
            }
        }
        return result
    }

    internal fun rows(stack: ItemStack): List<Row> {
        val iGun = IGun.getIGunOrNull(stack) ?: return emptyList()
        val gunId = iGun.getGunId(stack)
        val gunData = GunDataAccessor.getGunData(gunId) ?: return emptyList()
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val raw = snapshot.guns[gunId]?.data?.raw ?: return emptyList()
        val fireMode = iGun.getFireMode(stack)
        val modified = GunPropertyCache.of(stack, iGun, gunId, gunData) ?: return emptyList()
        // 不带配件算一遍就是上游各修改器里的“基础值”（含开火模式调整与全局倍率）
        val base = GunPropertyCache.compute(snapshot, raw, gunId, gunData, fireMode, emptyList())
        val attachmentIds = TACZGunPropertyResolver.collectAttachmentIds(stack, iGun)
        val (pitch, yaw) = TACZGunPropertyResolver.parseRecoilDefaults(raw).let { (pitch, yaw) ->
            Tweaks.eval(GunValue.VERTICAL_RECOIL, pitch) to Tweaks.eval(GunValue.HORIZONTAL_RECOIL, yaw)
        }
        val recoil = TACZAttachmentModifierRegistry.evalRecoil(
            TACZGunPropertyResolver.collectRecoilModifiers(snapshot, gunId, attachmentIds), pitch, yaw,
        )
        val speed = globalSpeedModifier()
        // 点射按点射间隔显示，不受配件影响
        val burstBpm = if (fireMode == FireMode.BURST) burstBpm(raw) else null

        fun row(property: Property, value: (GunPropertyCache) -> Number) =
            Row(property, value(base).toDouble(), value(modified).toDouble())

        return listOf(
            row(Property.ADS) { it.aimTimeS },
            row(Property.AMMO_SPEED) { it.ammoSpeed * speed },
            row(Property.ARMOR_IGNORE) { it.armorIgnore * 100f },
            row(Property.DAMAGE) { it.damage.first().damage },
            row(Property.EFFECTIVE_RANGE) { it.effectiveRange.coerceAtMost(MAX_RANGE) },
            row(Property.HEAD_SHOT) { it.headShotMultiplier },
            row(Property.HIPFIRE_INACCURACY) { it.inaccuracy["stand"] ?: 0f },
            row(Property.SNEAK_INACCURACY) { it.inaccuracy["sneak"] ?: 0f },
            row(Property.LIE_INACCURACY) { it.inaccuracy["lie"] ?: 0f },
            // 开镜散布显示为精准度：1 - 散布
            row(Property.AIM_ACCURACY) { (1f - (it.inaccuracy["aim"] ?: 0f)).coerceIn(0f, 1f) * 100f },
            row(Property.KNOCKBACK) { it.knockback },
            row(Property.PIERCE) { it.pierce },
            Row(Property.RECOIL_PITCH, pitch.toDouble(), recoil.left().eval(pitch.toDouble())),
            Row(Property.RECOIL_YAW, yaw.toDouble(), recoil.right().eval(yaw.toDouble())),
            row(Property.RPM) { (burstBpm ?: it.rpm).let { rpm -> if (perSecond) rpm / SECONDS_PER_MINUTE else rpm } },
            row(Property.WEIGHT) { it.weight },
        )
    }

    private fun titleKey(key: String): String = "gui.tacz.gun_refit.property_diagrams.$key"

    private fun burstBpm(raw: JsonObject): Int {
        val burst = (raw.get("burst_data") ?: raw.get("burst"))?.takeIf(JsonElement::isJsonObject)?.asJsonObject
        return (burst?.getAsJsonPrimitive("bpm")?.asInt ?: 200).coerceAtLeast(1)
    }

    private fun globalSpeedModifier(): Double = LegacyConfigManager.common.globalBulletSpeedModifier

    /** 附加内容：射速按每秒显示 */
    private val perSecond: Boolean get() = Tweaks.isOn { rps }

    private const val SECONDS_PER_MINUTE: Int = 60
    private const val AMMO_TITLE_KEY: String = "gui.tacz.gun_refit.property_diagrams.ammo_capacity"
    private const val EPSILON: Double = 1.0e-4
    private const val MAX_RANGE: Float = 1024f
}
