package com.tacz.legacy.addon.durability

import com.google.gson.JsonObject
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.SnapshotScopedCache
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZPackEntryType
import net.minecraft.util.ResourceLocation
import java.util.Optional

/** 随磨损变差的数值。[aliases] 是数据文件里可以用的其他写法 */
internal enum class WornStat(vararg aliases: String) {
    AMMO_SPEED("ammospeed"),
    DAMAGE("damage"),
    ARMOR_IGNORE("armorignore"),
    HEAD_SHOT("headshot"),
    KNOCKBACK("knockback"),
    PIERCE("pierce"),
    EFFECTIVE_RANGE("range"),
    RPM("rpm"),
    ADS("ads"),
    INACCURACY("inaccuracy"),
    RECOIL("recoil"),
    MOVE_SPEED("speed", "movement_speed"),
    WEIGHT("weight", "weight_modifier"),
    ;

    private val names: Set<String> = aliases.toSet() + name.lowercase()

    companion object {
        fun of(text: String): WornStat? = text.trim().lowercase().let { name -> values().firstOrNull { name in it.names } }
    }
}

/** 耐久比例从 [threshold] 降到 0 时，[stats] 的损失从 0 增加到 [maxReduction] */
internal class StatReduction(val stats: Set<WornStat>, val threshold: Float, val maxReduction: Float) {
    /** 剩下的比例，1 表示没有损失 */
    fun factor(durability: Float): Float =
        if (durability > threshold || threshold <= 0f) 1f else 1f - (maxReduction * (1f - durability / threshold)).coerceIn(0f, maxReduction)
}

/** 一把枪或一个配件的耐久数据 */
internal class DurabilityProfile(
    val maxDurability: Int,
    private val repairItem: String,
    val repairCost: Int,
    val xpCost: Float,
    val fireOnZero: Boolean,
    val jam: Boolean,
    val jamChance: Float,
    val jamThreshold: Float,
    val stats: List<StatReduction>,
) {
    val repairMaterial: RepairMaterial by lazy { RepairMaterial.parse(repairItem) }

    /** 卡弹几率：低于阈值后按剩余耐久的平方增加 */
    fun jamChance(durability: Float): Float {
        if (!jam || durability >= jamThreshold) {
            return 0f
        }
        val progress = (1f - durability / jamThreshold).coerceIn(0f, 1f)
        return jamChance * progress * progress
    }
}

/**
 * 每把枪、每个配件实际使用的耐久数据，优先顺序：设置里的单独数值 → 枪包里这把枪的文件 → 枪包里这一类的文件 → 设置里这一类的数值。
 * 枪包文件的位置与格式和 1.20.1 的耐久附加模组相同：`data/<命名空间>/gundb/<类型>.json` 或 `gundb/<枪的命名空间>/<枪>.json`。
 */
internal object DurabilityProfiles {
    private class Caches {
        val guns = SnapshotScopedCache<ResourceLocation, Optional<DurabilityProfile>>()
        val attachments = SnapshotScopedCache<ResourceLocation, Optional<DurabilityProfile>>()
    }

    @Volatile
    private var caches = Caches()

    /** 数据改变后调用（客户端用来刷新配方查看模组） */
    internal var onChanged: (() -> Unit)? = null

    internal fun reload() {
        caches = Caches()
        onChanged?.invoke()
    }

    fun ofGun(gunId: ResourceLocation): DurabilityProfile? {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        return caches.guns.get(snapshot, gunId) {
            val config = LegacyConfigManager.addons.durability
            resolve(gunId, snapshot.guns[gunId]?.index?.type, config.guns)
        }.orElse(null)
    }

    fun ofAttachment(attachmentId: ResourceLocation): DurabilityProfile? {
        val config = LegacyConfigManager.addons.durability
        if (!config.attachmentWear) {
            return null
        }
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        return caches.attachments.get(snapshot, attachmentId) {
            resolve(attachmentId, snapshot.attachments[attachmentId]?.index?.type, config.attachments)
        }.orElse(null)
    }

    private fun resolve(id: ResourceLocation, type: String?, types: Map<String, DurabilityValues>): Optional<DurabilityProfile> {
        val key = type?.lowercase() ?: return Optional.empty()
        val config = LegacyConfigManager.addons.durability
        val fields = HashMap<String, String>()
        types[key]?.let { fields.putAll(fieldsOf(it)) }
        if (config.usePackValues) {
            val files = TACZGunPackRuntimeRegistry.getSnapshot().addonData[TACZPackEntryType.ADDON_DURABILITY].orEmpty()
            // 文件是一份完整的数据，没有写的项目用附加模组的默认值，不沿用这一类的数值
            (findFile(files, id.toString()) ?: findFile(files, key))?.let { readFile(id.toString(), it) }?.let {
                fields.clear()
                fields.putAll(it)
            }
        }
        overridesOf(config.overrides)[id.toString()]?.let(fields::putAll)
        return Optional.ofNullable(build(id.toString(), fields, config))
    }

    /** `gundb` 命名空间以外的文件优先，这样枪包和整合包可以覆盖附加模组自带的数据 */
    private fun findFile(files: Map<ResourceLocation, JsonObject>, target: String): JsonObject? =
        files.entries.filter { it.key.path.replace('/', ':').equals(target, ignoreCase = true) }
            .minByOrNull { if (it.key.namespace == "gundb") 1 else 0 }?.value

    private fun fieldsOf(values: DurabilityValues): Map<String, String> = mapOf(
        MAX_DURABILITY to values.maxDurability.toString(),
        REPAIR_ITEM to values.repairItem,
        REPAIR_COST to values.repairCost.toString(),
        XP_COST to values.xpCost.toString(),
        JAM to values.jam.toString(),
        JAM_CHANCE to values.jamChance.toString(),
        JAM_THRESHOLD to values.jamThreshold.toString(),
        STATS to values.stats.joinToString(";"),
    )

    /** 文件写错时用设置里的数值，不让每次用到这把枪都抛出异常 */
    private fun readFile(id: String, json: JsonObject): Map<String, String>? = try {
        fieldsOf(json)
    } catch (exception: RuntimeException) {
        TACZLegacy.logger.warn("Ignored an invalid durability file of {}: {}", id, json, exception)
        null
    }

    internal fun fieldsOf(json: JsonObject): Map<String, String> {
        if (json.get("enabled")?.asBoolean == false) {
            return mapOf(MAX_DURABILITY to "0")
        }
        val fields = HashMap<String, String>()
        json.entrySet().forEach { (name, value) ->
            if (value.isJsonPrimitive) {
                fields[name.lowercase()] = value.asString
            }
        }
        json.get("Stats")?.takeIf { it.isJsonArray }?.asJsonArray?.let { array ->
            fields[STATS] = array.joinToString(";") { element ->
                val stat = element.asJsonObject
                val types = stat.get("Type").let { type -> if (type.isJsonArray) type.asJsonArray.map { it.asString } else listOf(type.asString) }
                "${types.joinToString("+")}:${stat.get("ReductionThreshold").asString}:${stat.get("MaxReduction").asString}"
            }
        }
        return fields
    }

    /** 每行：ID，然后是用空格隔开的“名字=值” */
    internal fun overridesOf(lines: List<String>): Map<String, Map<String, String>> = lines.map(String::trim).filter(String::isNotEmpty).associate { line ->
        val parts = line.split(Regex("\\s+"))
        parts.first().lowercase() to parts.drop(1).associate { it.substringBefore('=').lowercase() to it.substringAfter('=', "") }
    }

    private fun build(id: String, fields: Map<String, String>, config: DurabilityConfig): DurabilityProfile? {
        fun number(name: String, default: Double): Double {
            val text = fields[name] ?: return default
            return text.toDoubleOrNull()?.takeIf(Double::isFinite) ?: default.also { warn(id, "$name=$text") }
        }
        fun flag(name: String): Boolean = fields[name].toBoolean()
        val maxDurability = (number(MAX_DURABILITY, 1500.0) * config.durabilityMultiplier).toInt()
        if (fields.isEmpty() || number(MAX_DURABILITY, 1500.0) <= 0.0) {
            return null
        }
        return DurabilityProfile(
            maxDurability = maxDurability.coerceAtLeast(1),
            repairItem = fields[REPAIR_ITEM].orEmpty(),
            repairCost = number(REPAIR_COST, 5.0).toInt().coerceAtLeast(1),
            xpCost = number(XP_COST, 0.5).toFloat().coerceAtLeast(0f),
            fireOnZero = config.fireWhenBroken || flag(FIRE_ON_ZERO),
            jam = config.jamming && flag(JAM),
            jamChance = (number(JAM_CHANCE, 0.2) * config.jamChanceMultiplier).toFloat().coerceIn(0f, 1f),
            jamThreshold = number(JAM_THRESHOLD, 0.85).toFloat().coerceIn(0f, 1f),
            stats = if (config.statReduction) fields[STATS].orEmpty().split(';').filter(String::isNotBlank).mapNotNull { statReduction(id, it) } else emptyList(),
        )
    }

    private fun statReduction(id: String, text: String): StatReduction? {
        val parts = text.split(':').map(String::trim)
        val stats = parts.first().split('+').map(WornStat::of)
        val threshold = parts.getOrNull(1)?.toFloatOrNull()
        val reduction = parts.getOrNull(2)?.toFloatOrNull()
        if (parts.size != 3 || null in stats || threshold == null || reduction == null) {
            warn(id, text)
            return null
        }
        return StatReduction(stats.filterNotNull().toSet(), threshold.coerceIn(0f, 1f), reduction.coerceIn(0f, 1f))
    }

    private fun warn(id: String, text: String): Unit = TACZLegacy.logger.warn("Ignored an invalid durability value of {}: {}", id, text)

    private const val MAX_DURABILITY: String = "maxdurability"
    private const val REPAIR_ITEM: String = "repairitem"
    private const val REPAIR_COST: String = "repaircost"
    private const val XP_COST: String = "xpcost"
    private const val FIRE_ON_ZERO: String = "fireonzero"
    private const val JAM: String = "jam"
    private const val JAM_CHANCE: String = "jamchance"
    private const val JAM_THRESHOLD: String = "jamthreshold"
    private const val STATS: String = "stats"
}
