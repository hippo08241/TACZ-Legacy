package com.tacz.legacy.common.config

// 설정 값을 담는 객체. 여기 적힌 기본값이 유일한 기본값이다(ConfigDefinitions가 이 값을 파일 기본값으로 쓴다).

internal data class PreloadConfigValues(
    var defaultPackDebug: Boolean = false,
)

internal data class CommonConfigValues(
    var defaultGunFireSoundDistance: Int = 64,
    var defaultGunSilenceSoundDistance: Int = 16,
    var defaultGunOtherSoundDistance: Int = 16,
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
    var teleportDodgeEntityIds: List<String> = listOf(
        "minecraft:enderman",
        "srparasites:sim_enderman",
        "srparasites:sim_endermanhead",
        "srparasites:mar_enderman",
        "srparasites:fer_enderman",
        "mekanism:babyenderman"
    ),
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

internal data class ClientConfigValues(
    var holdToAim: Boolean = true,
    var holdToCrawl: Boolean = true,
    var autoReload: Boolean = false,
    var enableLaserFadeOut: Boolean = true,
    var gunLodRenderDistance: Int = 0,
    var bulletHoleParticleLife: Int = 400,
    var bulletHoleParticleFadeThreshold: Double = 0.98,
    var crosshairType: String = "DOT_1",
    var hitMarkerStartPosition: Double = 4.0,
    var headShotDebugHitbox: Boolean = false,
    var gunHudEnable: Boolean = true,
    var killAmountEnable: Boolean = true,
    var killAmountDurationSecond: Double = 3.0,
    var targetRenderDistance: Int = 128,
    var firstPersonBulletTracerEnable: Boolean = true,
    var disableInteractHudText: Boolean = false,
    var damageCounterResetTime: Int = 2000,
    var disableMovementAttributeFov: Boolean = true,
    var renderMuzzleSmoke: Boolean = true,
    var gunHurtBobMultiplier: Double = 0.1,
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
