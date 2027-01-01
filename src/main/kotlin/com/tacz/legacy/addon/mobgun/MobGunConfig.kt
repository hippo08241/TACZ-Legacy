package com.tacz.legacy.addon.mobgun

import com.tacz.legacy.addon.AddonConfigValues
import com.tacz.legacy.addon.AddonDefinition
import com.tacz.legacy.common.config.BooleanOption
import com.tacz.legacy.common.config.FloatOption
import com.tacz.legacy.common.config.StringListOption

/** 일반 몹이 손에 든 총을 쓰게 하는 에드온의 설정. 원작에는 없는 기능이다 */
internal class MobGunConfig : GunnerSettings {
    var enabled: Boolean = true
    var fightBack: Boolean = true
    var pickUpGuns: Boolean = false
    var endlessAmmo: Boolean = true
    override var attackRange: Double = 8.0
    var damageMultiplier: Double = 1.0
    override var extraInaccuracy: Double = 0.0
    override var fireDelayMultiplier: Double = 1.0
    var excludedEntities: List<String> = emptyList()

    internal companion object {
        private const val ID: String = "mob_guns"

        val DEFINITION: AddonDefinition<MobGunConfig> = AddonDefinition(
            ID,
            "Mob guns: any mob with a gun in its main hand, for example from /replaceitem or /summon, attacks with it.",
            AddonConfigValues::mobGuns,
            synced = listOf(
                BooleanOption("Enabled", ID, "Enable this add-on. When it is off, mobs only hold guns.", MobGunConfig::enabled),
                BooleanOption("FightBack", ID, "Mobs that have no enemy of their own, such as animals, shoot at whoever hurts them.", MobGunConfig::fightBack),
                BooleanOption(
                    "PickUpGuns", ID,
                    "Mobs that pick up items also pick up guns from the ground. When it is off, only mobs that were given a gun have one.",
                    MobGunConfig::pickUpGuns,
                ),
                BooleanOption(
                    "EndlessAmmo", ID,
                    "Mobs never run out of ammo. When it is off, they only have the ammo in the gun and go back to their usual attack after that.",
                    MobGunConfig::endlessAmmo,
                ),
                FloatOption("AttackRange", ID, "Mobs walk towards their target until they are this close, in blocks. They fire from any distance.", MobGunConfig::attackRange, 2f, 64f),
                FloatOption("DamageMultiplier", ID, "Multiplier for the damage of bullets and explosions of mobs.", MobGunConfig::damageMultiplier, 0f, 100f),
                FloatOption("ExtraInaccuracy", ID, "Mobs aim up to this many degrees off. 0: only the spread of the gun.", MobGunConfig::extraInaccuracy, 0f, 45f),
                FloatOption("FireDelayMultiplier", ID, "Multiplier for the pause between bursts.", MobGunConfig::fireDelayMultiplier, 0f, 20f),
                StringListOption("ExcludedEntities", ID, "IDs of mobs that never use guns, for example minecraft:zombie.", MobGunConfig::excludedEntities),
            ),
        )
    }
}
