package com.tacz.legacy.client.gui.config

import com.tacz.legacy.common.config.ConfigOption

/**
 * 配置界面的分类与选项顺序，与上游 compat/cloth 各 *ClothConfig 相同。
 *
 * 选项以配置文件里的键表示；名称与说明使用上游的语言键 `config.tacz.<组>.<分类>.<后缀>`。
 * 同一分类里没有列出的选项（本移植新增）排在最后，显示配置文件里的键与注释。
 */
internal object ConfigScreenLayout {
    /** @param file 所在的配置文件（client / common / compat / preload） */
    data class Option(val key: String, val suffix: String, val file: String? = null, val fileCategory: String? = null)

    data class Category(val file: String, val fileCategory: String, val langKey: String, val options: List<Option>)

    /** 旧版遗留的选项与开发用选项：和上游一样只能在配置文件里修改 */
    val HIDDEN: Set<String> = setOf("DefaultPackDebug", "ServerHitboxOffset", "ServerHitboxLatencyFix", "ServerHitboxLatencyMaxSaveMs")

    val CATEGORIES: List<Category> = listOf(
        category(
            "client", "key", "client.key",
            "HoldToAim" to "hold_to_aim",
            "HoldToCrawl" to "hold_to_crawl",
            "AutoReload" to "auto_reload",
        ),
        category(
            "client", "render", "client.render",
            "EnableLaserFadeOut" to "laser_fadeout",
            "RenderMuzzleSmoke" to "muzzle_smoke",
            "DisableThirdPersonOffhandAndHotbarGunRender" to "disable_third_person_offhand_and_hotbar_gun_render",
            // 本移植新增：上游以是否安装 PlayerAnimator 决定
            "EnablePlayerAnimation" to "player_animation",
            "GunLodRenderDistance" to "gun_lod_render_distance",
            "BulletHoleParticleLife" to "bullet_hole_particle_life",
            "BulletHoleParticleFadeThreshold" to "bullet_hole_particle_fade_threshold",
            "HitParticleEnable" to "hit_particle_enable",
            "HitExtraParticleEnable" to "hit_extra_particle_enable",
            "HitParticleMaxDistance" to "hit_particle_max_distance",
            "CrosshairType" to "crosshair_type",
            "HitMarketStartPosition" to "hit_market_start_position",
            "HeadShotDebugHitbox" to "head_shot_debug_hitbox",
            "GunHUDEnable" to "gun_hud_enable",
            "KillAmountEnable" to "kill_amount_enable",
            "KillAmountDurationSecond" to "kill_amount_duration_second",
            "TargetRenderDistance" to "target_render_distance",
            "FirstPersonBulletTracerEnable" to "first_person_bullet_tracer_enable",
            "DisableInteractHudText" to "disable_interact_hud_text",
            "AutoSelectGunSmithTableFilter" to "auto_select_gun_smith_table_filter",
            "RenderCreativePackSidebar" to "creative_pack_sidebar",
            "DamageCounterResetTime" to "damage_counter_reset_time",
            "DisableMovementAttributeFov" to "disable_movement_fov",
            "GunHurtBobMultiplier" to "gun_hurt_bob_multiplier",
            "EnableTaczIdInTooltip" to "enable_tooltip_id",
            "EnableBlockEntityTranslucent" to "enable_translucent",
            "EnableExperimentalScopeLens" to "scope_lens_enable",
            "EnableScopeThermal" to "scope_thermal_enable",
        ),
        category(
            "client", "sound", "client.sound",
            "HitSoundConcurrencyLimit" to "hit_sound_concurrency_limit",
            "DefaultSoundConcurrencyLimit" to "default_sound_concurrency_limit",
            "HighFrequencySoundConcurrencyLimit" to "high_frequency_sound_concurrency_limit",
            "FirstPersonAnimationSoundTracking" to "first_person_animation_sound_tracking",
        ),
        category(
            "client", "Zoom", "client.zoom",
            "ScreenDistanceCoefficient" to "screen_distance_coefficient",
            "ZoomSensitivityBaseMultiplier" to "zoom_sensitivity_base_multiplier",
        ),
        category(
            "common", "gun", "common.gun",
            "DefaultGunFireSoundDistance" to "default_gun_fire_sound_distance",
            "DefaultGunSilenceSoundDistance" to "default_gun_silence_sound_distance",
            "DefaultGunOtherSoundDistance" to "default_gun_other_sound_distance",
            "EnableGunSoundAnger" to "enable_gun_sound_anger",
            "DefaultGunSoundNeutralMobAngerDistance" to "default_gun_sound_neutral_mob_anger_distance",
            "DefaultGunSoundHostileMobAngerDistance" to "default_gun_sound_hostile_mob_anger_distance",
            "CreativePlayerConsumeAmmo" to "creative_player_consume_ammo",
            "AutoReloadWhenRespawn" to "auto_reload_when_respawn",
        ),
        category(
            "common", "ammo", "common.ammo",
            "ExplosiveAmmoDestroysBlock" to "explosive_ammo_destroys_blocks",
            "ExplosiveAmmoFire" to "explosive_ammo_fire",
            "ExplosiveAmmoKnockBack" to "explosive_ammo_knock_back",
            "ExplosiveAmmoVisibleDistance" to "explosive_ammo_visible_distance",
            "PassThroughBlocks" to "pass_through_blocks",
            "DestroyGlass" to "destroy_glass",
            "DestroyBlocks" to "destroy_blocks",
            "DestroyBlockHardnessThreshold" to "destroy_block_hardness_threshold",
            "IgniteBlock" to "ignite_block",
            "IgniteEntity" to "ignite_entity",
            "IgnoreTeamFriendlyFire" to "ignore_team_friendly_fire",
            "EnableBulletDamageIgnoreList" to "enable_bullet_damage_ignore_list",
            "BulletDamageIgnoreList" to "bullet_damage_ignore_list",
            "GlobalBulletSpeedModifier" to "global_speed_modifier",
        ),
        // “其他”的第一项写在 tacz-pre.cfg 里（上游 PreLoadConfig.override）
        Category(
            "common", "other", "config.tacz.common.other",
            listOf(
                Option("DefaultPackDebug", "default_pack_debug", file = "preload", fileCategory = "gunpack"),
                Option("TargetSoundDistance", "target_sound_distance"),
            ),
        ),
        // 本移植新增：与其他模组一起使用时的设置
        Category(
            "compat", "srparasites", "config.tacz.compat",
            listOf(
                Option("AdaptationBasis", "adaptation_basis"),
                Option("TeleportDodgeEntityIds", "teleport_dodge_entities", fileCategory = "entity_damage"),
                Option("PretendMeleeDamageEntityIds", "pretend_melee_entities", fileCategory = "entity_damage"),
                Option("VoidDamageEntityIds", "void_damage_entities", fileCategory = "entity_damage"),
                Option("MultiPartHitOnce", "multi_part_hit_once", fileCategory = "multi_part"),
                Option("MultiPartHitOnceExcludedIds", "multi_part_excluded_entities", fileCategory = "multi_part"),
                Option("LinkedPartEntityIds", "linked_part_entities", fileCategory = "multi_part"),
            ),
        ),
    )

    /** 附加内容的分类（tacz-addons.cfg）。分类与选项来自 AddonDefinition，这里只规定语言键 */
    const val ADDONS_KEY: String = "config.tacz.addon"

    /** @param category 配置文件里的分类，子分类用 `.` 隔开 */
    fun addonKey(category: String): String = "$ADDONS_KEY.$category"

    /** `ExtraSlots` → `config.tacz.addon.<分类>.extra_slots` */
    fun addonOptionKey(option: ConfigOption<*, *>): String =
        "${addonKey(option.translationCategory)}.${option.key.replace(CAMEL_BOUNDARY, "_").lowercase()}"

    private val CAMEL_BOUNDARY: Regex = Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")

    private fun category(file: String, fileCategory: String, langKey: String, vararg options: Pair<String, String>): Category =
        Category(file, fileCategory, "config.tacz.$langKey", options.map { (key, suffix) -> Option(key, suffix) })
}
