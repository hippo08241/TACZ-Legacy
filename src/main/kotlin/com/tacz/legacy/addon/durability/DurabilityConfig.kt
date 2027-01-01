package com.tacz.legacy.addon.durability

import com.tacz.legacy.addon.AddonConfigValues
import com.tacz.legacy.addon.AddonDefinition
import com.tacz.legacy.common.config.BooleanOption
import com.tacz.legacy.common.config.ConfigOption
import com.tacz.legacy.common.config.FloatOption
import com.tacz.legacy.common.config.IntOption
import com.tacz.legacy.common.config.NestedOption
import com.tacz.legacy.common.config.StringListOption
import com.tacz.legacy.common.config.StringOption

/** 총과 부착물에 내구도를 주는 에드온의 설정 */
internal class DurabilityConfig {
    var enabled: Boolean = false
    var attachmentWear: Boolean = true
    var jamming: Boolean = true
    var statReduction: Boolean = true
    var fireWhenBroken: Boolean = false
    var wearInCreative: Boolean = true
    var durabilityMultiplier: Double = 1.0
    var jamChanceMultiplier: Double = 1.0

    /** 걸림을 푸는 데 걸리는 최대 시간(초). 원본의 전용 동작이 평균 3.3초다 */
    var jamClearTime: Double = 3.5
    var tableEnchantability: Int = 0
    var usePackValues: Boolean = true

    /** 총이나 부착물 하나만 다르게 하는 값. 종류별 값 위에 덮어쓴다 */
    var overrides: List<String> = listOf(
        "tacz:rhino357 Jam=false",
        "tacz:taurus500 Jam=false",
        "tacz:taurus943 Jam=false",
        "tacz:fn_evolys Jam=false",
        "tacz:lonetrail RepairItem=$IRON XpCost=2 Jam=false Stats=AmmoSpeed+Inaccuracy:0.65:0.5;Damage+Recoil+ArmorIgnore+ADS:0.9:0.5;RPM:0.8:0.6",
        "tacz:minigun RepairItem=$SCRAP MaxDurability=2000 RepairCost=4 XpCost=2 Jam=false Stats=AmmoSpeed+Inaccuracy:0.65:0.5;Damage+Recoil+ArmorIgnore+ADS:0.9:0.5;RPM:0.8:0.6",
    )

    /** 화면에 안내를 보일지(각자의 설정) */
    var showMessages: Boolean = true

    /** 총 종류별 값. 키는 건팩의 총 종류 */
    val guns: Map<String, DurabilityValues> = linkedMapOf(
        "pistol" to DurabilityValues(
            800, COPPER, 16, 0.25, 0.25,
            "AmmoSpeed:0.8:0.75", "Damage+ADS:0.9:0.4", "RPM:0.8:0.5", "Recoil:0.9:1.0",
        ),
        "smg" to DurabilityValues(
            1200, IRON, 6, 1.0, 0.15,
            "AmmoSpeed+Inaccuracy:0.8:0.4", "Damage+Recoil+ArmorIgnore+ADS:0.9:0.65", "RPM:0.8:0.3",
        ),
        "rifle" to DurabilityValues(
            1000, IRON, 8, 1.0, 0.2,
            "AmmoSpeed:0.8:0.6", "Damage+Recoil+ArmorIgnore+ADS:0.9:0.65", "RPM+Inaccuracy:0.8:0.4",
        ),
        "dmr" to DurabilityValues(
            800, IRON, 10, 1.0, 0.2,
            "AmmoSpeed:0.8:0.6", "Damage+Recoil+ArmorIgnore+ADS:0.9:0.65", "RPM+Inaccuracy:0.8:0.3",
        ),
        "sniper" to DurabilityValues(
            600, IRON, 16, 1.5, 0.2,
            "AmmoSpeed:0.75:0.4", "Damage+Recoil+ArmorIgnore:0.75:0.5", "RPM:0.8:0.75", "ADS:0.9:0.8",
        ),
        "shotgun" to DurabilityValues(
            750, IRON, 10, 1.0, 0.33,
            "AmmoSpeed:0.8:0.6", "Damage+Recoil:0.9:0.65", "RPM+ADS:0.8:0.75", "Inaccuracy:0.75:0.4",
        ),
        "mg" to DurabilityValues(
            1000, IRON, 24, 0.5, 0.1,
            "AmmoSpeed+Inaccuracy:0.65:0.6", "Damage+Recoil+ArmorIgnore+ADS:0.9:0.5", "RPM:0.8:0.4",
        ),
        "rpg" to DurabilityValues(
            256, SCRAP, 2, 12.0, null,
            "AmmoSpeed:0.75:0.8", "Damage+Recoil+ArmorIgnore:0.75:0.5", "RPM:0.8:0.8", "ADS:0.9:0.8",
        ),
    )

    /** 부착물 종류별 값 */
    val attachments: Map<String, DurabilityValues> = linkedMapOf(
        "scope" to DurabilityValues(1200, COPPER, 6, 0.25, null, "ADS:0.9:0.1", "Inaccuracy:0.95:0.3"),
        "muzzle" to DurabilityValues(600, IRON, 2, 0.25, null, "AmmoSpeed+ArmorIgnore:0.85:0.3", "Recoil:0.7:0.3"),
        "stock" to DurabilityValues(1500, COPPER, 8, 0.25, null, "RPM:0.85:0.2"),
        "grip" to DurabilityValues(1500, COPPER, 4, 0.25, null, "Recoil:0.85:0.4"),
        "laser" to DurabilityValues(1200, IRON, 4, 0.25, null, "ADS:0.9:0.2"),
        "extended_mag" to DurabilityValues(1500, COPPER, 8, 0.25, null, "AmmoSpeed+Inaccuracy:0.85:0.2"),
    )

    internal companion object {
        private const val ID: String = "durability"

        private const val IRON: String = "#forge:ingots/iron"

        /** 1.12.2에는 구리와 네더라이트가 없으므로, 추가하는 모드가 없으면 뒤에 적은 것을 쓴다 */
        private const val COPPER: String = "#forge:ingots/copper,#forge:ingots/iron"
        private const val SCRAP: String = "minecraft:netherite_scrap,minecraft:diamond"

        private const val STATS_COMMENT: String =
            "Stats that get worse with wear. Each line: names joined with +, then the durability (0-1) where it starts, then how much is lost at 0 durability (0-1). " +
                "Names: AmmoSpeed, Damage, ArmorIgnore, HeadShot, Knockback, Pierce, Range, RPM, ADS, Inaccuracy, Recoil, Speed, Weight."

        val DEFINITION: AddonDefinition<DurabilityConfig> = AddonDefinition(
            ID,
            "Durability: guns and attachments wear out, lose stats, jam and are repaired on an anvil.",
            AddonConfigValues::durability,
            synced = listOf(
                BooleanOption("Enabled", ID, "Enable this add-on.", DurabilityConfig::enabled),
                BooleanOption("AttachmentWear", ID, "Attachments have durability too. A worn out attachment comes off the gun.", DurabilityConfig::attachmentWear),
                BooleanOption("Jamming", ID, "Worn guns can jam. Press the inspect key to clear a jam.", DurabilityConfig::jamming),
                BooleanOption("StatReduction", ID, "The stats of guns get worse with wear.", DurabilityConfig::statReduction),
                BooleanOption("FireWhenBroken", ID, "Guns with no durability left can still fire.", DurabilityConfig::fireWhenBroken),
                BooleanOption("WearInCreative", ID, "Guns also wear out in creative mode.", DurabilityConfig::wearInCreative),
                FloatOption("DurabilityMultiplier", ID, "Multiplier for the durability of everything.", DurabilityConfig::durabilityMultiplier, 0.01f, 100f),
                FloatOption("JamChanceMultiplier", ID, "Multiplier for the jam chance of all guns.", DurabilityConfig::jamChanceMultiplier, 0f, 100f),
                FloatOption(
                    "JamClearTime", ID, "Longest time to clear a jam in seconds. It is shorter for guns with a short inspect animation.",
                    DurabilityConfig::jamClearTime, 0.5f, 30f,
                ),
                IntOption(
                    "TableEnchantability", ID,
                    "Enchantability at the enchanting table (gold tools: 22, iron: 14). 0: Unbreaking and Mending only from books on an anvil.",
                    DurabilityConfig::tableEnchantability, 0, 100,
                ),
                BooleanOption(
                    "UsePackValues", ID,
                    "Use the durability files of gun packs (data/<namespace>/gundb/) instead of the values for the gun types below.",
                    DurabilityConfig::usePackValues,
                ),
                StringListOption(
                    "Overrides", ID,
                    "Different values for single guns or attachments. Each line: the id, then name=value pairs (MaxDurability, RepairItem, RepairCost, XpCost, " +
                        "Jam, JamChance, JamThreshold, FireOnZero, Stats with ; between the lines). MaxDurability=0: no durability.",
                    DurabilityConfig::overrides,
                ),
            ) + DurabilityConfig().guns.keys.flatMap { typeOptions(it, jams = true) { config -> config.guns.getValue(it) } } +
                DurabilityConfig().attachments.keys.flatMap { typeOptions(it, jams = false) { config -> config.attachments.getValue(it) } },
            local = listOf(
                BooleanOption("ShowMessages", ID, "Show a message when a gun is jammed or broken.", DurabilityConfig::showMessages),
            ),
            onChanged = DurabilityProfiles::reload,
        )

        private fun typeOptions(type: String, jams: Boolean, select: (DurabilityConfig) -> DurabilityValues): List<ConfigOption<DurabilityConfig, *>> {
            val category = "$ID.$type"
            val options = listOfNotNull(
                IntOption("MaxDurability", category, "Number of shots until it is worn out. 0: no durability.", DurabilityValues::maxDurability, 0, 1_000_000),
                StringOption(
                    "RepairItem", category,
                    "Repair item for the anvil: an item (minecraft:iron_ingot, with @1 for metadata), ore:<ore dictionary name> or #<tag>. " +
                        "Of several separated by commas, the first one that exists is used.",
                    DurabilityValues::repairItem,
                ),
                IntOption("RepairCost", category, "Number of items for a full repair.", DurabilityValues::repairCost, 1, 64),
                FloatOption("XpCost", category, "Experience levels per repair item.", DurabilityValues::xpCost, 0f, 100f),
                BooleanOption("Jam", category, "Guns of this type can jam.", DurabilityValues::jam).takeIf { jams },
                FloatOption("JamChance", category, "Jam chance per shot when almost no durability is left (0-1).", DurabilityValues::jamChance, 0f, 1f).takeIf { jams },
                FloatOption("JamThreshold", category, "Guns start to jam below this durability (0-1).", DurabilityValues::jamThreshold, 0f, 1f).takeIf { jams },
                StringListOption("Stats", category, STATS_COMMENT, DurabilityValues::stats),
            )
            return options.map { NestedOption(it, "$ID.type", select) }
        }
    }
}

/** 총이나 부착물 한 종류의 값. [jamChance]에 null을 주면 걸리지 않는 종류다 */
internal class DurabilityValues(
    var maxDurability: Int,
    var repairItem: String,
    var repairCost: Int,
    var xpCost: Double,
    jamChance: Double?,
    vararg stats: String,
) {
    var jam: Boolean = jamChance != null
    var jamChance: Double = jamChance ?: 0.2
    var jamThreshold: Double = 0.85
    var stats: List<String> = stats.toList()
}
