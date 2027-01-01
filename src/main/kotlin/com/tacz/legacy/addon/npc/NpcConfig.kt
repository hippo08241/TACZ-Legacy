package com.tacz.legacy.addon.npc

import com.tacz.legacy.addon.AddonConfigValues
import com.tacz.legacy.addon.AddonDefinition
import com.tacz.legacy.addon.mobgun.GunnerSettings
import com.tacz.legacy.common.config.BooleanOption
import com.tacz.legacy.common.config.FloatOption
import com.tacz.legacy.common.config.IntOption
import com.tacz.legacy.common.config.StringOption

/** 총을 쓰는 NPC 에드온의 설정. 장비·편·구조물은 config/tacz/npcs의 JSON 파일에 있다([NpcData]) */
internal class NpcConfig : GunnerSettings {
    var enabled: Boolean = false
    var replaceInStructures: Boolean = true
    var structureChanceMultiplier: Double = 1.0

    /** 몬스터처럼 저절로 나타나는 비중. 1.12.2에는 약탈자 전초기지가 없어서 따로 둔 설정이며 원본에는 없다 */
    var naturalSpawnWeight: Int = 0
    var naturalSpawnLoadout: String = "illagers"
    var maxHealth: Double = 20.0
    var followRange: Double = 48.0
    override var attackRange: Double = 8.0
    var damageMultiplier: Double = 1.0
    override var extraInaccuracy: Double = 0.0
    override var fireDelayMultiplier: Double = 1.0
    var friendlyFire: Boolean = true
    var pickUpItems: Boolean = true

    internal companion object {
        private const val ID: String = "npc"

        val DEFINITION: AddonDefinition<NpcConfig> = AddonDefinition(
            ID,
            "NPCs: people who fight with guns. Equipment, factions and structures: config/tacz/npcs/*.json. /tacz npc <loadout> spawns one.",
            AddonConfigValues::npc,
            synced = listOf(
                BooleanOption("Enabled", ID, "Enable this add-on. When it is off, no new NPCs appear and the existing ones do not fight.", NpcConfig::enabled),
                BooleanOption("ReplaceInStructures", ID, "Some of the inhabitants of villages and woodland mansions are replaced with NPCs (npcs/structures.json).", NpcConfig::replaceInStructures),
                FloatOption("StructureChanceMultiplier", ID, "Multiplier for the chances in npcs/structures.json.", NpcConfig::structureChanceMultiplier, 0f, 100f),
                IntOption(
                    "NaturalSpawnWeight", ID,
                    "Let NPCs spawn in the dark like monsters in the overworld. 0: never, 100: as often as zombies.",
                    NpcConfig::naturalSpawnWeight, 0, 1000,
                ),
                StringOption("NaturalSpawnLoadout", ID, "The loadout of NPCs that spawn like monsters (a name in npcs/loadouts.json).", NpcConfig::naturalSpawnLoadout),
                FloatOption("MaxHealth", ID, "Maximum health of newly spawned NPCs.", NpcConfig::maxHealth, 1f, 1024f),
                FloatOption("FollowRange", ID, "How far newly spawned NPCs notice enemies, in blocks.", NpcConfig::followRange, 4f, 128f),
                FloatOption("AttackRange", ID, "NPCs walk towards their target until they are this close, in blocks. They fire from any distance.", NpcConfig::attackRange, 2f, 64f),
                FloatOption("DamageMultiplier", ID, "Multiplier for the damage done by NPCs.", NpcConfig::damageMultiplier, 0f, 100f),
                FloatOption("ExtraInaccuracy", ID, "NPCs aim up to this many degrees off. 0: only the spread of the gun.", NpcConfig::extraInaccuracy, 0f, 45f),
                FloatOption("FireDelayMultiplier", ID, "Multiplier for the pause between bursts of NPCs.", NpcConfig::fireDelayMultiplier, 0f, 20f),
                BooleanOption("FriendlyFire", ID, "NPCs can hurt their allies.", NpcConfig::friendlyFire),
                BooleanOption("PickUpItems", ID, "NPCs pick up armor, and guns when they have none (needs the gamerule mobGriefing).", NpcConfig::pickUpItems),
            ),
        )
    }
}
