package com.tacz.legacy.common.config

// 설정 값을 담는 객체. 여기 적힌 기본값이 유일한 기본값이다(ConfigDefinitions가 이 값을 파일 기본값으로 쓴다).

internal data class PreloadConfigValues(
    var defaultPackDebug: Boolean = false,
)

internal data class CommonConfigValues(
    var defaultGunFireSoundDistance: Int = 64,
    var defaultGunSilenceSoundDistance: Int = 16,
    var defaultGunOtherSoundDistance: Int = 16,
    var enableGunSoundAnger: Boolean = true,
    var defaultGunSoundNeutralMobAngerDistance: Int = 24,
    var defaultGunSoundHostileMobAngerDistance: Int = 32,
    var creativePlayerConsumeAmmo: Boolean = true,
    var autoReloadWhenRespawn: Boolean = false,
    var explosiveAmmoDestroysBlock: Boolean = true,
    var explosiveAmmoFire: Boolean = false,
    var explosiveAmmoKnockBack: Boolean = true,
    var explosiveAmmoVisibleDistance: Int = 192,
    var passThroughBlocks: List<String> = emptyList(),
    var destroyGlass: Boolean = true,
    /** 原版没有方块标签，用矿物词典代替上游的 #forge:glass / #forge:glass_panes */
    var destroyBlocks: List<String> = listOf("#blockGlass", "#paneGlass"),
    var destroyBlockHardnessThreshold: Double = 1.0,
    var igniteBlock: Boolean = true,
    var igniteEntity: Boolean = true,
    var globalBulletSpeedModifier: Double = 2.0,
    var ignoreTeamFriendlyFire: Boolean = false,
    var enableBulletDamageIgnoreList: Boolean = false,
    var bulletDamageIgnoreList: List<String> = listOf("minecraft:painting", "minecraft:item_frame"),
    var legacyDefaultPackDebug: Boolean = false,
    var targetSoundDistance: Int = 128,
    var serverHitboxOffset: Double = 3.0,
    var serverHitboxLatencyFix: Boolean = true,
    var serverHitboxLatencyMaxSaveMs: Double = 1000.0,
)

/** 기생충이 총에 적응할 때의 기준. 설정 파일에는 [id]로 적는다 */
internal enum class AdaptationBasis(internal val id: String) {
    /** 탄약 종류마다 따로 (9mm, 5.56x45 …) */
    AMMO("ammo"),

    /** 총의 분류마다 따로 (권총, 소총, 저격총 …) */
    GUN_TYPE("gun_type"),

    /** 총마다 따로 (AK-47, M4A1 …) */
    GUN("gun"),
}

/** 다른 모드와 함께 쓸 때의 설정 */
internal data class CompatConfigValues(
    var adaptationBasis: AdaptationBasis = AdaptationBasis.AMMO,
    var teleportDodgeEntityIds: List<String> = listOf(
        "minecraft:enderman",
        "srparasites:sim_enderman",
        "srparasites:sim_endermanhead",
        "srparasites:mar_enderman",
        "srparasites:fer_enderman",
        "mekanism:babyenderman"
    ),
    /** 원작 엔티티 태그 tacz:use_void_damage_on, tacz:pretend_melee_damage_on */
    var voidDamageEntityIds: List<String> = emptyList(),
    var pretendMeleeDamageEntityIds: List<String> = emptyList(),
    /** [multiPartHitOnceEntityIds]의 몹은 부위가 여러 개여도 총알 한 발, 폭발 한 번에 한 번만 맞는다 */
    var multiPartHitOnce: Boolean = true,
    /** 여기에 없는 몹(엔더 드래곤 등)은 원작처럼 부위마다 따로 맞고 관통 수도 부위마다 준다. `모드 ID:*`는 그 모드의 몹 전부 */
    var multiPartHitOnceEntityIds: List<String> = listOf("srparasites:*"),
    /** 엔티티 여러 개가 이어져 한 마리인 몹. [LinkedPartConfigRead] */
    var linkedPartEntityIds: List<String> = listOf(
        // Scape and Run: Parasites 1.10.x의 벌레. 마디마다 따로 된 생물이다
        "srparasites:pri_tozoon=getFollowing",
        "srparasites:pri_burrower=getFollowing",
        "srparasites:ada_tozoon=getFollowing",
        "srparasites:ada_burrower=getFollowing",
        "srparasites:carrier_worm=getFollowing",
    ),
)

internal data class ClientConfigValues(
    var holdToAim: Boolean = true,
    var holdToCrawl: Boolean = true,
    var autoReload: Boolean = false,
    var enableLaserFadeOut: Boolean = true,
    var gunLodRenderDistance: Int = 0,
    var bulletHoleParticleLife: Int = 400,
    var bulletHoleParticleFadeThreshold: Double = 0.98,
    var hitParticleEnable: Boolean = true,
    var hitExtraParticleEnable: Boolean = true,
    var hitParticleMaxDistance: Int = 64,
    var crosshairType: String = "DOT_1",
    var hitMarkerStartPosition: Double = 4.0,
    var headShotDebugHitbox: Boolean = false,
    var gunHudEnable: Boolean = true,
    var killAmountEnable: Boolean = true,
    var killAmountDurationSecond: Double = 3.0,
    var targetRenderDistance: Int = 128,
    var firstPersonBulletTracerEnable: Boolean = true,
    var disableInteractHudText: Boolean = false,
    var autoSelectGunSmithTableFilter: Boolean = true,
    var renderCreativePackSidebar: Boolean = true,
    var damageCounterResetTime: Int = 2000,
    var disableMovementAttributeFov: Boolean = true,
    var renderMuzzleSmoke: Boolean = true,
    var hitSoundConcurrencyLimit: Int = 1,
    var defaultSoundConcurrencyLimit: Int = 2,
    var highFrequencySoundConcurrencyLimit: Int = 4,
    var firstPersonAnimationSoundTracking: Boolean = false,
    var enableExperimentalScopeLens: Boolean = true,
    var enableScopeThermal: Boolean = true,
    var scopeThermalBlacklist: List<String> = listOf("minecraft:armor_stand"),
    var scopeThermalWhitelist: List<String> = emptyList(),
    var gunHurtBobMultiplier: Double = 0.1,
    var enablePlayerAnimation: Boolean = true,
    var disableThirdPersonOffhandAndHotbarGunRender: Boolean = false,
    var enableTaczIdInTooltip: Boolean = true,
    var blockEntityTranslucent: Boolean = false,
    var screenDistanceCoefficient: Double = 1.33,
    var zoomSensitivityBaseMultiplier: Double = 1.0,
)

internal data class ServerConfigValues(
    var interactKeyWhitelistBlocks: List<String> = emptyList(),
    var interactKeyWhitelistEntities: List<String> = emptyList(),
    var interactKeyBlacklistBlocks: List<String> = emptyList(),
    var interactKeyBlacklistEntities: List<String> = emptyList(),
    var gunPegboardWhitelistItems: List<String> = emptyList(),
    var gunPegboardBlacklistItems: List<String> = emptyList(),
    /** 1.12에 없는 제작 재료의 대체품. 기본값은 원작 기본 팩에 나오는 재료만 */
    var materialSubstitutes: List<String> = listOf(
        "minecraft:copper_ingot=minecraft:redstone_block",
        "minecraft:copper_block=minecraft:redstone_block",
        "minecraft:netherite_ingot=minecraft:skull@1",
        "minecraft:amethyst_shard=minecraft:quartz",
        "minecraft:shroomlight=minecraft:sea_lantern",
        "minecraft:crying_obsidian=minecraft:obsidian",
    ),
    var enableTableFilter: Boolean = true,
    var serverShootNetworkCheck: Boolean = true,
    var serverShootCooldownCheck: Boolean = true,
    var damageBaseMultiplier: Double = 1.0,
    var armorIgnoreBaseMultiplier: Double = 1.0,
    var headShotBaseMultiplier: Double = 1.0,
    var weightSpeedMultiplier: Double = 0.015,
    var headShotAabb: List<String> = emptyList(),
    var ammoBoxStackSize: Int = 3,
    var bulletHitBlockEffectSendDistance: Int = 128,
    var useHipFireInaccuracyWhileAirborne: Boolean = false,
    var enableCrawl: Boolean = true,
    var enableCrawlWithoutGun: Boolean = true,
    var crawlMaxUpAngle: Double = 45.0,
    var crawlMaxDownAngle: Double = 30.0,
)
