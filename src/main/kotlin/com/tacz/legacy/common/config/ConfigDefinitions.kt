package com.tacz.legacy.common.config

/**
 * 모든 설정 항목의 정의(파일 키·분류·설명·범위). 키와 분류는 원작 TACZ의 설정 이름을 따른다.
 * 기본값은 [ConfigValues.kt]의 값 객체에 있다.
 */
internal object ConfigDefinitions {
    internal const val PRELOAD_GUNPACK_CATEGORY_COMMENT: String =
        "When enabled, the mod will not try to overwrite the default pack under .minecraft/tacz.\n" +
            "Since 1.0.4, the overwriting only runs when the client or dedicated server starts."

    internal val PRELOAD: List<ConfigOption<PreloadConfigValues, *>> = listOf(
        BooleanOption("DefaultPackDebug", "gunpack", "When enabled, the default exported gun pack will not be overwritten.", PreloadConfigValues::defaultPackDebug),
    )

    internal val COMMON: List<ConfigOption<CommonConfigValues, *>> = listOf(
        IntOption("DefaultGunFireSoundDistance", "gun", "The default fire sound range (block).", CommonConfigValues::defaultGunFireSoundDistance, 0, Int.MAX_VALUE),
        IntOption("DefaultGunSilenceSoundDistance", "gun", "The silencer default fire sound range (block).", CommonConfigValues::defaultGunSilenceSoundDistance, 0, Int.MAX_VALUE),
        IntOption("DefaultGunOtherSoundDistance", "gun", "The range (block) of other gun sounds, reloading sounds, etc.", CommonConfigValues::defaultGunOtherSoundDistance, 0, Int.MAX_VALUE),
        BooleanOption("EnableGunSoundAnger", "gun", "Whether unsilenced gunfire from survival players angers nearby hostile and neutral mobs.", CommonConfigValues::enableGunSoundAnger),
        IntOption("DefaultGunSoundNeutralMobAngerDistance", "gun", "The default gunfire anger range (block) for neutral mobs. Multiplied by the gun fire sound multiplier, capped at 64.", CommonConfigValues::defaultGunSoundNeutralMobAngerDistance, 0, 64),
        IntOption("DefaultGunSoundHostileMobAngerDistance", "gun", "The default gunfire anger range (block) for hostile mobs. Multiplied by the gun fire sound multiplier, capped at 64.", CommonConfigValues::defaultGunSoundHostileMobAngerDistance, 0, 64),
        BooleanOption("CreativePlayerConsumeAmmo", "gun", "Whether or not the player will consume ammo in creative mode.", CommonConfigValues::creativePlayerConsumeAmmo),
        BooleanOption("AutoReloadWhenRespawn", "gun", "Auto reload all guns in the player inventory after respawn.", CommonConfigValues::autoReloadWhenRespawn),

        BooleanOption("ExplosiveAmmoDestroysBlock", "ammo", "Warning: Ammo with explosive properties can break blocks.", CommonConfigValues::explosiveAmmoDestroysBlock),
        BooleanOption("ExplosiveAmmoFire", "ammo", "Warning: Ammo with explosive properties can set surroundings on fire.", CommonConfigValues::explosiveAmmoFire),
        BooleanOption("ExplosiveAmmoKnockBack", "ammo", "Ammo with explosive properties can add knockback effect.", CommonConfigValues::explosiveAmmoKnockBack),
        IntOption("ExplosiveAmmoVisibleDistance", "ammo", "The distance at which the explosion effect can be seen.", CommonConfigValues::explosiveAmmoVisibleDistance, 0, Int.MAX_VALUE),
        StringListOption("PassThroughBlocks", "ammo", "Blocks that bullets can pass through. Accepts block IDs and ore dictionary names prefixed with #, e.g. minecraft:glass or #blockGlass.", CommonConfigValues::passThroughBlocks),
        BooleanOption("DestroyGlass", "ammo", "Allow bullets to destroy blocks listed in DestroyBlocks without drops. The name is retained for compatibility; the list is not limited to glass.", CommonConfigValues::destroyGlass),
        StringListOption("DestroyBlocks", "ammo", "Blocks that bullets can destroy when DestroyGlass is enabled, subject to DestroyBlockHardnessThreshold. Accepts block IDs and ore dictionary names prefixed with #, e.g. minecraft:glass or #blockGlass.", CommonConfigValues::destroyBlocks),
        FloatOption("DestroyBlockHardnessThreshold", "ammo", "Maximum block hardness for direct bullet destruction. Blocks above this threshold or with negative hardness (unbreakable) are never destroyed, even if listed in DestroyBlocks. Default: 1.0; vanilla glass has hardness 0.3.", CommonConfigValues::destroyBlockHardnessThreshold, 0.0f, Float.MAX_VALUE),
        BooleanOption("IgniteBlock", "ammo", "Whether ammo can ignite blocks.", CommonConfigValues::igniteBlock),
        BooleanOption("IgniteEntity", "ammo", "Whether ammo can ignite entities.", CommonConfigValues::igniteEntity),
        FloatOption("GlobalBulletSpeedModifier", "ammo", "Global bullet speed modifier.", CommonConfigValues::globalBulletSpeedModifier, 0.01f, 20.0f),
        BooleanOption("IgnoreTeamFriendlyFire", "ammo", "Bullets pass through members of the shooter's scoreboard team when friendly fire is disabled, without consuming pierce count.", CommonConfigValues::ignoreTeamFriendlyFire),
        BooleanOption("EnableBulletDamageIgnoreList", "ammo", "Enable the entity bullet damage ignore list. Listed entities are ignored by bullet hit detection and take no damage or knockback from ammo explosions.", CommonConfigValues::enableBulletDamageIgnoreList),
        StringListOption("BulletDamageIgnoreList", "ammo", "Entity IDs protected from bullets and ammo explosions when EnableBulletDamageIgnoreList is enabled.", CommonConfigValues::bulletDamageIgnoreList),

        BooleanOption("DefaultPackDebug", "other", "Deprecated: now move to .minecraft/tacz/tacz-pre.cfg or config/tacz/tacz-pre.cfg.", CommonConfigValues::legacyDefaultPackDebug),
        IntOption("TargetSoundDistance", "other", "The farthest sound distance of the target, including minecarts type.", CommonConfigValues::targetSoundDistance, 0, Int.MAX_VALUE),
        FloatOption("ServerHitboxOffset", "other", "DEV: Server hitbox offset.", CommonConfigValues::serverHitboxOffset, -1024.0f, 1024.0f),
        BooleanOption("ServerHitboxLatencyFix", "other", "Server hitbox latency fix.", CommonConfigValues::serverHitboxLatencyFix),
        FloatOption(
            "ServerHitboxLatencyMaxSaveMs", "other", "The maximum latency (in milliseconds) for the server hitbox latency fix saved.",
            CommonConfigValues::serverHitboxLatencyMaxSaveMs, 250.0f, 60000.0f,
        ),
    )

    /** 다른 모드와 함께 쓸 때의 설정(tacz-compat.cfg). 피해 계산은 서버에서만 하므로 클라이언트에 동기화하지 않는다 */
    internal val COMPAT: List<ConfigOption<CompatConfigValues, *>> = listOf(
        ChoiceOption(
            "AdaptationBasis", "srparasites",
            "What parasites from Scape and Run: Parasites adapt to when a player shoots them.\n" +
                "ammo: each ammo type separately (9mm, 5.56x45, ...).\n" +
                "gun_type: each gun category separately (pistol, rifle, sniper, ...).\n" +
                "gun: each gun separately (AK-47, M4A1, ...).\n" +
                "How many different things a parasite can adapt to is limited by the config of Scape and Run: Parasites.",
            CompatConfigValues::adaptationBasis, AdaptationBasis.values().toList(), AdaptationBasis::id,
        ),
        StringListOption("TeleportDodgeEntityIds", "entity_damage", "Entities that ignore projectile (indirect) attacks. Bullets hit listed entities as direct damage from the shooter so they still take damage. Vanilla endermen and their subclasses are always included.", CompatConfigValues::teleportDodgeEntityIds),
        StringListOption("VoidDamageEntityIds", "entity_damage", "Entities that take void-like bullet damage, which ignores invulnerability, creative mode and totems. Replaces the entity tag tacz:use_void_damage_on.", CompatConfigValues::voidDamageEntityIds),
        StringListOption("PretendMeleeDamageEntityIds", "entity_damage", "Entities that treat bullets as a direct attack by the shooter instead of a projectile. Replaces the entity tag tacz:pretend_melee_damage_on.", CompatConfigValues::pretendMeleeDamageEntityIds),
        BooleanOption(
            "MultiPartHitOnce", "multi_part",
            "Creatures listed in MultiPartHitOnceEntityIds are hit once by one bullet, explosion or melee attack, even when they have several hitboxes.\n" +
                "The damage is that of the first hitbox hit, and passing through the other ones does not use up pierce count.\n" +
                "On all other creatures (ender dragon, ...) every hitbox takes the damage and uses up pierce count, like TACZ for 1.20.1.",
            CompatConfigValues::multiPartHitOnce,
        ),
        StringListOption("MultiPartHitOnceEntityIds", "multi_part", "Entities MultiPartHitOnce applies to. modid:* means all entities of that mod.", CompatConfigValues::multiPartHitOnceEntityIds),
        StringListOption(
            "LinkedPartEntityIds", "multi_part",
            "Creatures made of several entities in a row, such as worms with one entity per segment. MultiPartHitOnce treats them as one creature when they are in MultiPartHitOnceEntityIds.\n" +
                "Format: entity=member. The member is a field or a method without parameters of that entity which gives the entity in front of it, as an entity, a UUID or an entity ID.\n" +
                "Hitboxes that are not creatures themselves are found automatically and do not need to be listed.",
            CompatConfigValues::linkedPartEntityIds,
        ),
    )

    /** 파일을 나누기 전에 [COMPAT]의 항목이 있던 tacz-common.cfg의 분류 */
    internal const val COMPAT_OLD_CATEGORY: String = "ammo"

    internal val CLIENT: List<ConfigOption<ClientConfigValues, *>> = listOf(
        BooleanOption("HoldToAim", "key", "Hold right mouse button to aim.", ClientConfigValues::holdToAim),
        BooleanOption("HoldToCrawl", "key", "Hold the crawl button to crawl.", ClientConfigValues::holdToCrawl),
        BooleanOption("AutoReload", "key", "Try to reload automatically when the gun is empty.", ClientConfigValues::autoReload),

        BooleanOption("EnableLaserFadeOut", "render", "Apply fade-out effect on the laser beam.", ClientConfigValues::enableLaserFadeOut),
        IntOption("GunLodRenderDistance", "render", "How far to display the LOD model, 0 means always display.", ClientConfigValues::gunLodRenderDistance, 0, Int.MAX_VALUE),
        IntOption("BulletHoleParticleLife", "render", "The existence time of bullet hole particles, in tick.", ClientConfigValues::bulletHoleParticleLife, 0, Int.MAX_VALUE),
        FloatOption(
            "BulletHoleParticleFadeThreshold", "render", "The threshold for fading out when rendering bullet hole particles.",
            ClientConfigValues::bulletHoleParticleFadeThreshold, 0.0f, 1.0f,
        ),
        BooleanOption("HitParticleEnable", "render", "Whether or not to spawn extra hit particles when bullets leave bullet holes", ClientConfigValues::hitParticleEnable),
        BooleanOption("HitExtraParticleEnable", "render", "Whether or not to spawn display-configured extra hit particles. Disabling this keeps the basic block hit particles.", ClientConfigValues::hitExtraParticleEnable),
        IntOption("HitParticleMaxDistance", "render", "The farthest distance to spawn extra hit particles, 0 means always spawn", ClientConfigValues::hitParticleMaxDistance, 0, Int.MAX_VALUE),
        StringOption("CrosshairType", "render", "The crosshair when holding a gun.", ClientConfigValues::crosshairType),
        FloatOption("HitMarketStartPosition", "render", "The starting position of the hit marker.", ClientConfigValues::hitMarkerStartPosition, -1024.0f, 1024.0f),
        BooleanOption("HeadShotDebugHitbox", "render", "Whether or not to display the head shot hitbox.", ClientConfigValues::headShotDebugHitbox),
        BooleanOption("GunHUDEnable", "render", "Whether or not to display the gun HUD.", ClientConfigValues::gunHudEnable),
        BooleanOption("KillAmountEnable", "render", "Whether or not to display the kill amount.", ClientConfigValues::killAmountEnable),
        FloatOption("KillAmountDurationSecond", "render", "The duration of the kill amount, in second.", ClientConfigValues::killAmountDurationSecond, 0.0f, 600.0f),
        IntOption(
            "TargetRenderDistance", "render", "The farthest render distance of the target, including minecarts type.",
            ClientConfigValues::targetRenderDistance, 0, Int.MAX_VALUE,
        ),
        BooleanOption("FirstPersonBulletTracerEnable", "render", "Whether or not to render first person bullet trail.", ClientConfigValues::firstPersonBulletTracerEnable),
        BooleanOption("DisableInteractHudText", "render", "Disable the interact HUD text in the center of the screen.", ClientConfigValues::disableInteractHudText),
        BooleanOption(
            "AutoSelectGunSmithTableFilter", "render",
            "Whether or not to automatically select the gun smith table's held item filter when opening it with a gun, attachment or ammo in main hand.",
            ClientConfigValues::autoSelectGunSmithTableFilter,
        ),
        BooleanOption(
            "RenderCreativePackSidebar", "render",
            "Whether or not to display the content pack sidebar in TACZ creative tabs. Disabling this also restores all items in the current tab.",
            ClientConfigValues::renderCreativePackSidebar,
        ),
        IntOption("DamageCounterResetTime", "render", "Max time the damage counter will reset.", ClientConfigValues::damageCounterResetTime, 10, Int.MAX_VALUE),
        BooleanOption(
            "DisableMovementAttributeFov", "render", "Disable the FOV effect from the movement speed attribute while holding a gun.",
            ClientConfigValues::disableMovementAttributeFov,
        ),
        BooleanOption(
            "EnableExperimentalScopeLens", "render",
            "Enable scope lens effects configured by each attachment display. Uses the existing scope window and keeps the normal aiming magnification.",
            ClientConfigValues::enableExperimentalScopeLens,
        ),
        BooleanOption(
            "EnableScopeThermal", "render",
            "Allow thermal imaging for attachments whose display selects a thermal vision mode. Disabling this uses their normal optical lens. Requires EnableExperimentalScopeLens.",
            ClientConfigValues::enableScopeThermal,
        ),
        StringListOption(
            "ScopeThermalBlacklist", "render",
            "Entity IDs that never show as heat sources in thermal scopes, e.g. minecraft:armor_stand. Players are minecraft:player. Takes precedence over ScopeThermalWhitelist.",
            ClientConfigValues::scopeThermalBlacklist,
        ),
        StringListOption(
            "ScopeThermalWhitelist", "render",
            "Non-living entity IDs that also show as heat sources in thermal scopes. Living entities are heat sources unless blacklisted.",
            ClientConfigValues::scopeThermalWhitelist,
        ),
        IntOption(
            "HitSoundConcurrencyLimit", "sound",
            "Max active hit marker sounds for the same entity and sound id. 0 disables this limit.",
            ClientConfigValues::hitSoundConcurrencyLimit, 0, 128,
        ),
        IntOption(
            "DefaultSoundConcurrencyLimit", "sound",
            "Max active normal gun sounds for the same entity and sound id. 0 disables this limit.",
            ClientConfigValues::defaultSoundConcurrencyLimit, 0, 128,
        ),
        IntOption(
            "HighFrequencySoundConcurrencyLimit", "sound",
            "Max active high-frequency gun sounds, such as shooting and animation keyframe sounds, for the same entity and sound id. 0 disables this limit.",
            ClientConfigValues::highFrequencySoundConcurrencyLimit, 0, 128,
        ),
        BooleanOption(
            "FirstPersonAnimationSoundTracking", "sound",
            "Play your own gun and animation keyframe sounds from your eye position instead of directly under you. This can improve compatibility with physical sound mods, but may introduce slight stereo drift while moving.",
            ClientConfigValues::firstPersonAnimationSoundTracking,
        ),
        BooleanOption(
            "RenderMuzzleSmoke", "render", "Whether or not to render the renew (snowstorm particle) muzzle smoke. Disable this if translucent smoke has issues with shaders.",
            ClientConfigValues::renderMuzzleSmoke,
        ),
        BooleanOption(
            "EnablePlayerAnimation", "render",
            "true: full-body third person gun animations, the same as the original with the PlayerAnimator mod installed. false: the simple arm pose, the same as the original without PlayerAnimator. Disable this if another player animation mod conflicts.",
            ClientConfigValues::enablePlayerAnimation,
        ),
        BooleanOption(
            "DisableThirdPersonOffhandAndHotbarGunRender", "render", "Disable rendering guns in the offhand and hotbar on the player's body in third person.",
            ClientConfigValues::disableThirdPersonOffhandAndHotbarGunRender,
        ),
        FloatOption(
            "GunHurtBobMultiplier", "render",
            "First-person vanilla hurt tilt multiplier while holding a gun in the main hand. 0 disables it, 1 preserves vanilla strength.",
            ClientConfigValues::gunHurtBobMultiplier, 0.0f, 1.0f,
        ),
        BooleanOption(
            "EnableTaczIdInTooltip", "render", "Enable the display of the TACZ ID in the tooltip when advanced tooltip is enabled.",
            ClientConfigValues::enableTaczIdInTooltip,
        ),
        BooleanOption("EnableBlockEntityTranslucent", "render", "Enable translucent block-entity rendering.", ClientConfigValues::blockEntityTranslucent),

        FloatOption("ScreenDistanceCoefficient", "Zoom", "Screen distance coefficient for zoom.", ClientConfigValues::screenDistanceCoefficient, 0.0f, 3.0f),
        FloatOption("ZoomSensitivityBaseMultiplier", "Zoom", "Zoom sensitivity base multiplier.", ClientConfigValues::zoomSensitivityBaseMultiplier, 0.0f, 2.0f),
    )

    internal val ENABLE_TABLE_FILTER: BooleanOption<ServerConfigValues> = BooleanOption(
        "EnableDefaultGunSmithTableFilter", "misc", "Enable the recipe limit of the default gunsmith table or not.", ServerConfigValues::enableTableFilter,
    )
    internal val SERVER_SHOOT_NETWORK_CHECK: BooleanOption<ServerConfigValues> = BooleanOption(
        "ServerShootNetworkCheck", "misc", "Do server-side network checks while shooting or not.", ServerConfigValues::serverShootNetworkCheck,
    )
    internal val SERVER_SHOOT_COOLDOWN_CHECK: BooleanOption<ServerConfigValues> = BooleanOption(
        "ServerShootCooldownCheck", "misc", "Do server-side shoot cooldown checks or not.", ServerConfigValues::serverShootCooldownCheck,
    )

    /** 서버 설정: 원작에서는 접속한 클라이언트에 동기화되는 SyncConfig에 해당한다 */
    internal val SERVER: List<ConfigOption<ServerConfigValues, *>> = listOf(
        StringListOption(
            "InteractKeyWhitelistBlocks", "interact_key", "These whitelist blocks can be interacted with when the interact key is pressed.",
            ServerConfigValues::interactKeyWhitelistBlocks,
        ),
        StringListOption(
            "InteractKeyWhitelistEntities", "interact_key", "These whitelist entities can be interacted with when the interact key is pressed.",
            ServerConfigValues::interactKeyWhitelistEntities,
        ),
        StringListOption(
            "InteractKeyBlacklistBlocks", "interact_key", "These blacklist blocks cannot be interacted with when the interact key is pressed.",
            ServerConfigValues::interactKeyBlacklistBlocks,
        ),
        StringListOption(
            "InteractKeyBlacklistEntities", "interact_key", "These blacklist entities cannot be interacted with when the interact key is pressed.",
            ServerConfigValues::interactKeyBlacklistEntities,
        ),
        StringListOption(
            "GunPegboardWhitelistItems", "gun_pegboard", "Extra item ids allowed on the gun pegboard, in addition to TACZ guns, attachments, ammo, and ammo boxes.",
            ServerConfigValues::gunPegboardWhitelistItems,
        ),
        StringListOption(
            "GunPegboardBlacklistItems", "gun_pegboard",
            "Item ids denied on the gun pegboard. This list takes priority over the default allowed TACZ item types and whitelist.",
            ServerConfigValues::gunPegboardBlacklistItems,
        ),
        StringListOption(
            "MaterialSubstitutes", "recipe",
            "Items used in gun pack recipes instead of materials that do not exist in this game. One material per line: material=item, item, ...\n" +
                "Material: a modern item id (minecraft:netherite_scrap) or an item tag prefixed with # (#forge:plates/steel).\n" +
                "Item: a 1.12 item id with optional metadata (minecraft:skull@1, @* for any), or an ore dictionary name (ore:ingotSteel). Any listed item works.\n" +
                "A material that exists, for example because a backport mod adds it, is always used itself. The default list only covers the default gun pack.",
            ServerConfigValues::materialSubstitutes,
        ),

        FloatOption(
            "DamageBaseMultiplier", "base_multiplier", "All base damage numbers are multiplied by this factor.",
            ServerConfigValues::damageBaseMultiplier, 0.0f, Float.MAX_VALUE,
        ),
        FloatOption(
            "ArmorIgnoreBaseMultiplier", "base_multiplier", "All armor ignore damage numbers are multiplied by this factor.",
            ServerConfigValues::armorIgnoreBaseMultiplier, 0.0f, Float.MAX_VALUE,
        ),
        FloatOption(
            "HeadShotBaseMultiplier", "base_multiplier", "All head shot damage numbers are multiplied by this factor.",
            ServerConfigValues::headShotBaseMultiplier, 0.0f, Float.MAX_VALUE,
        ),
        FloatOption(
            "WeightSpeedMultiplier", "base_multiplier", "Movement speed decrease per kg of weight.",
            ServerConfigValues::weightSpeedMultiplier, -1.0f, Float.MAX_VALUE,
        ),

        StringListOption(
            "HeadShotAABB", "misc", "The entity head hitbox during headshots. Format: modid:entity [x1, y1, z1, x2, y2, z2]",
            ServerConfigValues::headShotAabb,
        ),
        IntOption("AmmoBoxStackSize", "misc", "The maximum stack size of ammo that the ammo box can hold.", ServerConfigValues::ammoBoxStackSize, 1, Int.MAX_VALUE),
        IntOption(
            "BulletHitBlockEffectSendDistance", "misc", "The farthest distance for the server to send bullet hit block effect packets, 0 means no limit.",
            ServerConfigValues::bulletHitBlockEffectSendDistance, 0, Int.MAX_VALUE,
        ),
        BooleanOption(
            "EnableCrawl", "misc", "Whether or not players are allowed to use the crawl feature. Requires the Aqua Acrobatics mod for the crawling pose.",
            ServerConfigValues::enableCrawl,
        ),
        BooleanOption(
            "EnableCrawlWithoutGun", "misc", "Allow players to crawl without holding a TACZ gun. EnableCrawl must also be enabled.",
            ServerConfigValues::enableCrawlWithoutGun,
        ),
        FloatOption(
            "CrawlMaxUpAngle", "misc",
            "Maximum upward look angle in degrees while crawling with a gun. Set both crawl angle limits to 90 for the full vanilla pitch range.",
            ServerConfigValues::crawlMaxUpAngle, 0.0f, 90.0f,
        ),
        FloatOption(
            "CrawlMaxDownAngle", "misc", "Maximum downward look angle in degrees while crawling with a gun.",
            ServerConfigValues::crawlMaxDownAngle, 0.0f, 90.0f,
        ),
        BooleanOption(
            "UseHipFireInaccuracyWhileAirborne", "misc",
            "Use only move or stand hip-fire inaccuracy while not on the ground, including jumping and falling. Ignore aiming, prone, and sneaking inaccuracy.",
            ServerConfigValues::useHipFireInaccuracyWhileAirborne,
        ),
        ENABLE_TABLE_FILTER,
        SERVER_SHOOT_NETWORK_CHECK,
        SERVER_SHOOT_COOLDOWN_CHECK,
    )
}
