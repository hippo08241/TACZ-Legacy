package com.tacz.legacy.common.foundation

import net.minecraft.util.EnumParticleTypes

/**
 * 1.13+ 粒子 id → 1.12 粒子类型。1.12 没有营火烟，用 cloud 近似（参见 docs/DIFFERENCES.md）。
 */
internal object LegacyParticleNames {
    enum class Kind { SIMPLE, BLOCK_STATE }

    /** @param defaultColor 包未指定颜色时使用（营火烟在 1.12 用 cloud 近似，染成灰色） */
    class Resolved(val type: EnumParticleTypes, val kind: Kind, val defaultColor: FloatArray? = null)

    private val CAMPFIRE_SMOKE_GREY = floatArrayOf(0.6f, 0.6f, 0.6f)

    private val MODERN_TO_LEGACY: Map<String, EnumParticleTypes> = mapOf(
        "cloud" to EnumParticleTypes.CLOUD,
        "end_rod" to EnumParticleTypes.END_ROD,
        "smoke" to EnumParticleTypes.SMOKE_NORMAL,
        "large_smoke" to EnumParticleTypes.SMOKE_LARGE,
        "campfire_cosy_smoke" to EnumParticleTypes.CLOUD,
        "campfire_signal_smoke" to EnumParticleTypes.CLOUD,
        "white_smoke" to EnumParticleTypes.CLOUD,
        "mycelium" to EnumParticleTypes.TOWN_AURA,
        "poof" to EnumParticleTypes.EXPLOSION_NORMAL,
        "explosion" to EnumParticleTypes.EXPLOSION_LARGE,
        "explosion_emitter" to EnumParticleTypes.EXPLOSION_HUGE,
        "flame" to EnumParticleTypes.FLAME,
        "soul_fire_flame" to EnumParticleTypes.FLAME,
        "small_flame" to EnumParticleTypes.FLAME,
        "lava" to EnumParticleTypes.LAVA,
        "dust" to EnumParticleTypes.REDSTONE,
        "dust_color_transition" to EnumParticleTypes.REDSTONE,
        "bubble" to EnumParticleTypes.WATER_BUBBLE,
        "splash" to EnumParticleTypes.WATER_SPLASH,
        "rain" to EnumParticleTypes.WATER_DROP,
        "crit" to EnumParticleTypes.CRIT,
        "enchanted_hit" to EnumParticleTypes.CRIT_MAGIC,
        "firework" to EnumParticleTypes.FIREWORKS_SPARK,
        "electric_spark" to EnumParticleTypes.FIREWORKS_SPARK,
        "witch" to EnumParticleTypes.SPELL_WITCH,
        "portal" to EnumParticleTypes.PORTAL,
        "note" to EnumParticleTypes.NOTE,
        "heart" to EnumParticleTypes.HEART,
        "snowflake" to EnumParticleTypes.SNOW_SHOVEL,
        "item_snowball" to EnumParticleTypes.SNOWBALL,
        "dripping_water" to EnumParticleTypes.DRIP_WATER,
        "dripping_lava" to EnumParticleTypes.DRIP_LAVA,
        "smoke_large" to EnumParticleTypes.SMOKE_LARGE,
    )

    fun resolve(raw: String?): Resolved? {
        if (raw.isNullOrBlank()) return null
        val first = raw.trim().split(Regex("\\s+"), limit = 2)[0].lowercase()
        val colon = first.indexOf(':')
        if (colon >= 0 && first.substring(0, colon) != "minecraft") return null
        val name = if (colon >= 0) first.substring(colon + 1) else first
        when (name) {
            "block", "blockcrack", "block_marker" -> return Resolved(EnumParticleTypes.BLOCK_CRACK, Kind.BLOCK_STATE)
            "falling_dust", "falling_dust_block" -> return Resolved(EnumParticleTypes.FALLING_DUST, Kind.BLOCK_STATE)
            "item" -> return null
        }
        if (name == "campfire_cosy_smoke" || name == "campfire_signal_smoke") {
            return Resolved(EnumParticleTypes.CLOUD, Kind.SIMPLE, CAMPFIRE_SMOKE_GREY)
        }
        MODERN_TO_LEGACY[name]?.let { return Resolved(it, Kind.SIMPLE) }
        return EnumParticleTypes.getByName(name)?.let { Resolved(it, Kind.SIMPLE) }
    }
}
