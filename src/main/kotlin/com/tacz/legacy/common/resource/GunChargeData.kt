package com.tacz.legacy.common.resource

import com.google.gson.JsonObject
import com.tacz.legacy.api.item.gun.FireMode

/** 蓄力方式（上游 1.2.0 ChargeType） */
public enum class GunChargeType {
    /** 按住蓄力，蓄满自动开火 */
    AUTO,
    /** 按住蓄力，松开时蓄力达到开火阈值才开火 */
    HOLD,
    /** 按一下开始蓄力，蓄满自动开火（松开也继续蓄力） */
    DELAY,
}

/**
 * 某个开火模式的蓄力配置（上游 1.2.0 ChargeData，枪械数据 `charging` 字段，按开火模式区分）。
 * 进度单位与 increase_per_tick 一致，每客户端 tick 增减一次。
 */
public data class GunChargeData(
    val type: GunChargeType = GunChargeType.AUTO,
    val increasePerTick: Float = 0.2f,
    val decreasePerTick: Float = 0.5f,
    val decreaseOnFire: Float = 0.0f,
    val maxCharge: Float = 1.0f,
    val fireThreshold: Float = 0.6f,
    val chargeDuringCooldown: Boolean = true,
) {
    public companion object {
        /** 解析 `charging`：键为开火模式（auto / semi / burst），值为蓄力配置。 */
        @JvmStatic
        public fun parseMap(charging: JsonObject?): Map<FireMode, GunChargeData> {
            if (charging == null) {
                return emptyMap()
            }
            val result = LinkedHashMap<FireMode, GunChargeData>()
            for ((key, value) in charging.entrySet()) {
                val mode = when (key.lowercase()) {
                    "auto" -> FireMode.AUTO
                    "semi" -> FireMode.SEMI
                    "burst" -> FireMode.BURST
                    else -> continue
                }
                if (!value.isJsonObject) {
                    continue
                }
                result[mode] = parse(value.asJsonObject)
            }
            return result
        }

        @JvmStatic
        public fun parse(obj: JsonObject): GunChargeData {
            val defaults = GunChargeData()
            fun float(name: String, fallback: Float): Float =
                obj.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asFloat ?: fallback
            val type = when (obj.get("type")?.takeIf { it.isJsonPrimitive }?.asString?.lowercase()) {
                "hold" -> GunChargeType.HOLD
                "delay" -> GunChargeType.DELAY
                else -> GunChargeType.AUTO
            }
            return GunChargeData(
                type = type,
                increasePerTick = float("increase_per_tick", defaults.increasePerTick),
                decreasePerTick = float("decrease_per_tick", defaults.decreasePerTick),
                decreaseOnFire = float("decrease_on_fire", defaults.decreaseOnFire),
                maxCharge = float("max_charge", defaults.maxCharge),
                fireThreshold = float("fire_threshold", defaults.fireThreshold),
                chargeDuringCooldown = obj.get("charge_during_cooldown")
                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: defaults.chargeDuringCooldown,
            )
        }
    }
}
