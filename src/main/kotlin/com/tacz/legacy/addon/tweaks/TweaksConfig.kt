package com.tacz.legacy.addon.tweaks

import com.tacz.legacy.addon.AddonConfigValues
import com.tacz.legacy.addon.AddonDefinition
import com.tacz.legacy.api.modifier.Modifier
import com.tacz.legacy.api.modifier.ModifierEvaluator
import com.tacz.legacy.common.config.BooleanOption
import com.tacz.legacy.common.config.ChoiceOption
import com.tacz.legacy.common.config.ConfigOption
import com.tacz.legacy.common.config.FloatOption
import com.tacz.legacy.common.config.NestedOption
import com.tacz.legacy.common.config.StringListOption
import com.tacz.legacy.common.config.StringOption

/**
 * 총 조작, 수치, 총알을 바꾸는 여러 항목을 모은 에드온의 설정.
 * 항목과 기본값은 TaCZ Tweaks 2.15.0(GPLv3)과 같다. 1.12.2에 해당하지 않아 뺀 항목은 docs/DIFFERENCES.md에 적는다.
 */
internal class TweaksConfig {
    var enabled: Boolean = false

    var sharedGunSounds: Boolean = false
    var forceFirstPersonShootingSound: Boolean = false
    var betterInaccuracy: Boolean = false
    var betterGunTilt: Boolean = false
    var bulletProtection: Boolean = false
    var endermenEvadeBullets: Boolean = false
    var disableRefitOnAdventure: Boolean = false
    var infiniteAmmoDisablesConsumption: Boolean = false

    // 각자의 설정
    var monoConversion: Boolean = false
    var alwaysFilterByHand: Boolean = true
    var rps: Boolean = false
    var forceDefaultHitAndKillSounds: Boolean = false
    var suppressHeadHitSounds: Boolean = false
    var suppressFleshHitSounds: Boolean = false
    var suppressKillSounds: Boolean = false
    var hideHitMarkers: Boolean = false

    val gun: Gun = Gun()
    val crawl: Crawl = Crawl()
    val compat: Compat = Compat()
    val debug: Debug = Debug()

    /** 모든 총의 수치를 한꺼번에 바꾸는 값. 키는 [GunValue] */
    val modifiers: Map<GunValue, ValueModifier> = GunValue.values().associateWith { ValueModifier() }

    internal class Gun {
        var shootWhileSprinting: Boolean = true
        var sprintWhileReloading: Boolean = true
        var reloadWhileShooting: Boolean = true
        var reloadDiscardsMagazine: Boolean = false
        var reloadDiscardsMagazineExclusions: List<String> = listOf("tacz:m870", "tacz:db_short", "tacz:db_long")
        var fireSelectWhileShooting: Boolean = false
        var disableUnderwater: Boolean = false
        var allowUnload: Boolean = true
        var unloadBulletInBarrel: Boolean = true

        // 각자의 설정
        var manualBolting: Boolean = false
        var cancelInspection: Boolean = false
        var disableBulletCulling: Boolean = false
        var reduceSensitivityKeyMultiplier: Double = 0.5
        var disableReduceSensitivityKeyWhileAiming: Boolean = false
        var tiltGunKeyCancelsSprint: Boolean = true
        var tiltGunKeyTriggersReduceSensitivity: Boolean = true
    }

    internal class Crawl {
        var enabled: Boolean = true

        // 각자의 설정
        var dynamicPitchLimit: Boolean = false
        var tiltGun: TiltGunWhileCrawling = TiltGunWhileCrawling.DEFAULT
    }

    internal class Compat {
        var firstAid: Boolean = true
        var immersiveVehicles: Boolean = true
    }

    internal class Debug {
        var bulletInteractions: Boolean = false
        var bulletParticles: Boolean = false
        var bulletSounds: Boolean = false
        var meleeInteractions: Boolean = false
    }

    internal companion object {
        private const val ID: String = "tweaks"
        private const val GUN: String = "$ID.gun"
        private const val CRAWL: String = "$ID.crawl"
        private const val COMPAT: String = "$ID.compat"
        private const val DEBUG: String = "$ID.debug"
        private const val MODIFIERS: String = "$ID.modifiers"

        val DEFINITION: AddonDefinition<TweaksConfig> = AddonDefinition(
            ID,
            "Tweaks: more ways to handle guns, balancing of all guns at once, and bullets that break or pierce blocks by rules of gun packs.",
            AddonConfigValues::tweaks,
            synced = listOf<ConfigOption<TweaksConfig, *>>(
                BooleanOption("Enabled", ID, "Enable this add-on.", TweaksConfig::enabled),
                BooleanOption("SharedGunSounds", ID, "Other players hear the sounds you make with a gun, such as reloading.", TweaksConfig::sharedGunSounds),
                BooleanOption(
                    "ForceFirstPersonShootingSound", ID,
                    "Shots of others use the first person sound instead of the third person one.", TweaksConfig::forceFirstPersonShootingSound,
                ),
                BooleanOption(
                    "BetterInaccuracy", ID,
                    "Combine the spread of several states. For example, sneaking while aiming has less spread than only aiming.",
                    TweaksConfig::betterInaccuracy,
                ),
                BooleanOption(
                    "BetterGunTilt", ID,
                    "Tilting the gun reduces the spread. Sneaking no longer tilts the gun, only the 'Tilt Gun' key does.", TweaksConfig::betterGunTilt,
                ),
                BooleanOption("BulletProtection", ID, "The Projectile Protection enchantment reduces bullet damage.", TweaksConfig::bulletProtection),
                BooleanOption("EndermenEvadeBullets", ID, "Endermen teleport away from bullets.", TweaksConfig::endermenEvadeBullets),
                BooleanOption("DisableRefitOnAdventure", ID, "Attachments cannot be changed in adventure mode.", TweaksConfig::disableRefitOnAdventure),
                BooleanOption(
                    "InfiniteAmmoDisablesConsumption", ID,
                    "Shooting does not use up the magazine while the player has infinite ammo, such as a creative ammo box.",
                    TweaksConfig::infiniteAmmoDisablesConsumption,
                ),
            ) + nested(
                TweaksConfig::gun,
                BooleanOption("ShootWhileSprinting", GUN, "Guns can be fired while sprinting.", Gun::shootWhileSprinting),
                BooleanOption("SprintWhileReloading", GUN, "Sprinting is possible while reloading.", Gun::sprintWhileReloading),
                BooleanOption("ReloadWhileShooting", GUN, "Reloading is possible right after a shot, also while holding the fire key.", Gun::reloadWhileShooting),
                BooleanOption("ReloadDiscardsMagazine", GUN, "Reloading throws away the ammo left in the magazine.", Gun::reloadDiscardsMagazine),
                StringListOption(
                    "ReloadDiscardsMagazineExclusions", GUN, "IDs of guns that ReloadDiscardsMagazine does not apply to.", Gun::reloadDiscardsMagazineExclusions,
                ),
                BooleanOption("FireSelectWhileShooting", GUN, "The fire mode can be changed right after a shot.", Gun::fireSelectWhileShooting),
                BooleanOption("DisableUnderwater", GUN, "Guns do not fire under water.", Gun::disableUnderwater),
                BooleanOption("AllowUnload", GUN, "The key to unload a gun works.", Gun::allowUnload),
                BooleanOption("UnloadBulletInBarrel", GUN, "Unloading also takes out the round in the chamber.", Gun::unloadBulletInBarrel),
            ) + nested(
                TweaksConfig::crawl,
                BooleanOption("CrawlEnabled", CRAWL, "The crawl key of this mod works. Turn it off to use the crawling of another mod.", Crawl::enabled),
            ) + nested(
                TweaksConfig::compat,
                BooleanOption("FirstAid", COMPAT, "First Aid: bullets hurt the body part they hit.", Compat::firstAid),
                BooleanOption("ImmersiveVehicles", COMPAT, "Immersive Vehicles: bullets use the exact shape of vehicles.", Compat::immersiveVehicles),
            ) + nested(
                TweaksConfig::debug,
                BooleanOption("BulletInteractions", DEBUG, "Write to the log which bullet_interactions file is used.", Debug::bulletInteractions),
                BooleanOption("BulletParticles", DEBUG, "Write to the log which bullet_particles file is used.", Debug::bulletParticles),
                BooleanOption("BulletSounds", DEBUG, "Write to the log which bullet_sounds file is used.", Debug::bulletSounds),
                BooleanOption("MeleeInteractions", DEBUG, "Write to the log which melee_interactions file is used.", Debug::meleeInteractions),
            ) + GunValue.values().flatMap(::modifierOptions),
            local = listOf<ConfigOption<TweaksConfig, *>>(
                BooleanOption(
                    "MonoConversion", ID, "Mix stereo gun sounds of others into one channel, so you can hear where they come from.", TweaksConfig::monoConversion,
                ),
                BooleanOption("AlwaysFilterByHand", ID, "The gun smith table always filters by the item in hand.", TweaksConfig::alwaysFilterByHand),
                BooleanOption("RPS", ID, "Show rounds per second instead of rounds per minute in the gun stats.", TweaksConfig::rps),
                BooleanOption(
                    "ForceDefaultHitAndKillSounds", ID, "Use the default hit and kill sounds for every gun.", TweaksConfig::forceDefaultHitAndKillSounds,
                ),
                BooleanOption("SuppressHeadHitSounds", ID, "No sound when you land a headshot.", TweaksConfig::suppressHeadHitSounds),
                BooleanOption("SuppressFleshHitSounds", ID, "No sound when you hit something other than the head.", TweaksConfig::suppressFleshHitSounds),
                BooleanOption("SuppressKillSounds", ID, "No sound when you kill something.", TweaksConfig::suppressKillSounds),
                BooleanOption("HideHitMarkers", ID, "Hide the hit markers.", TweaksConfig::hideHitMarkers),
            ) + nested(
                TweaksConfig::gun,
                BooleanOption(
                    "ManualBolting", GUN, "Bolt action guns are not bolted by themselves after a shot. Click once more to bolt.", Gun::manualBolting,
                ),
                BooleanOption("CancelInspection", GUN, "Press the inspect key again within 3 seconds to stop inspecting.", Gun::cancelInspection),
                BooleanOption("DisableBulletCulling", GUN, "Always draw bullets, so they do not vanish at the edge of the screen.", Gun::disableBulletCulling),
                FloatOption(
                    "ReduceSensitivityKeyMultiplier", GUN, "Mouse sensitivity while the 'Reduce Sensitivity' key is held.",
                    Gun::reduceSensitivityKeyMultiplier, 0f, 1f,
                ),
                BooleanOption(
                    "DisableReduceSensitivityKeyWhileAiming", GUN, "The 'Reduce Sensitivity' key has no effect while aiming.",
                    Gun::disableReduceSensitivityKeyWhileAiming,
                ),
                BooleanOption("TiltGunKeyCancelsSprint", GUN, "The 'Tilt Gun' key stops sprinting.", Gun::tiltGunKeyCancelsSprint),
                BooleanOption(
                    "TiltGunKeyTriggersReduceSensitivity", GUN, "The 'Tilt Gun' key also works as the 'Reduce Sensitivity' key.",
                    Gun::tiltGunKeyTriggersReduceSensitivity,
                ),
            ) + nested(
                TweaksConfig::crawl,
                BooleanOption("DynamicPitchLimit", CRAWL, "While crawling, you cannot look further up when a block is right in front of you.", Crawl::dynamicPitchLimit),
                ChoiceOption(
                    "TiltGun", CRAWL, "Tilt the gun while crawling. default: while sneaking, always, never.",
                    Crawl::tiltGun, TiltGunWhileCrawling.values().toList(), TiltGunWhileCrawling::id,
                ),
            ),
            onChanged = Tweaks::onConfigChanged,
        )

        private fun <P : Any> nested(select: (TweaksConfig) -> P, vararg options: ConfigOption<P, *>): List<ConfigOption<TweaksConfig, *>> =
            options.map { NestedOption(it, it.category, select) }

        private fun modifierOptions(value: GunValue): List<ConfigOption<TweaksConfig, *>> {
            val category = "$MODIFIERS.${value.id}"
            return listOf(
                FloatOption("Addend", category, "Added to the value.", ValueModifier::addend, -100_000f, 100_000f),
                FloatOption("Multiplier", category, "The value is multiplied by this after the addition.", ValueModifier::multiplier, 0f, 100_000f),
                StringOption(
                    "Function", category,
                    "Lua code that calculates the value at the end. x: the value after addition and multiplication, r: the original value, y: the result. " +
                        "Example: if (x > 20) then y = r + 5 else y = x * 3 end",
                    ValueModifier::function,
                ),
            ).map { option -> NestedOption(option, MODIFIERS) { it.modifiers.getValue(value) } }
        }
    }
}

/** 엎드렸을 때 총을 기울일지 */
internal enum class TiltGunWhileCrawling(val id: String) {
    DEFAULT("default"),
    ALWAYS("always"),
    NEVER("never"),
}

/** 한꺼번에 바꿀 수 있는 총의 수치. 순서는 설정 화면의 순서다 */
internal enum class GunValue(val id: String) {
    DAMAGE("damage"),
    PLAYER_DAMAGE("player_damage"),
    HEADSHOT("headshot"),
    PLAYER_HEADSHOT("player_headshot"),
    ARMOR_IGNORE("armor_ignore"),
    SPEED("speed"),
    GRAVITY("gravity"),
    FRICTION("friction"),
    AIM_TIME("aim_time"),
    INACCURACY("inaccuracy"),
    STAND_INACCURACY("stand_inaccuracy"),
    AIM_INACCURACY("aim_inaccuracy"),
    MOVE_INACCURACY("move_inaccuracy"),
    SNEAK_INACCURACY("sneak_inaccuracy"),
    CRAWL_INACCURACY("crawl_inaccuracy"),
    RPM("rpm"),
    VERTICAL_RECOIL("vertical_recoil"),
    HORIZONTAL_RECOIL("horizontal_recoil"),
    AIM_VERTICAL_RECOIL("aim_vertical_recoil"),
    AIM_HORIZONTAL_RECOIL("aim_horizontal_recoil"),
    CRAWL_VERTICAL_RECOIL("crawl_vertical_recoil"),
    CRAWL_HORIZONTAL_RECOIL("crawl_horizontal_recoil"),
}

/** 더하기, 곱하기, Lua 계산식의 순서로 적용한다. 부착물의 수치와 같은 계산기를 쓴다 */
internal class ValueModifier {
    var addend: Double = 0.0
    var multiplier: Double = 1.0
    var function: String = ""

    val isIdentity: Boolean
        get() = addend == 0.0 && multiplier == 1.0 && function.isBlank()

    fun eval(value: Double): Double =
        if (isIdentity) value else ModifierEvaluator.eval(Modifier(addend = addend, multiplier = multiplier, function = function), value)
}
