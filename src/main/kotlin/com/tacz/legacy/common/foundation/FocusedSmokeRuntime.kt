package com.tacz.legacy.common.foundation

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.event.EntityHurtByGunEvent
import com.tacz.legacy.api.event.EntityKillByGunEvent
import com.tacz.legacy.api.event.GunFireEvent
import com.tacz.legacy.api.event.GunShootEvent
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.common.entity.EntityKineticBullet
import net.minecraft.entity.monster.EntityPigZombie
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.BoltType
import com.tacz.legacy.common.resource.GunCombatData
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.TACZDisplayDefinition
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZLoadedAttachment
import com.tacz.legacy.common.resource.TACZLoadedGun
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.item.ItemStack
import net.minecraft.server.MinecraftServer
import net.minecraft.util.ResourceLocation
import net.minecraftforge.event.entity.EntityJoinWorldEvent
import net.minecraftforge.event.world.ExplosionEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.PlayerEvent
import net.minecraftforge.fml.relauncher.Side
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal data class FocusedSmokeDisplaySummary(
    val displayId: ResourceLocation,
    val defaultAnimationType: String?,
    val defaultAnimationId: ResourceLocation?,
    val stateMachineId: ResourceLocation?,
    val soundKeys: List<String>,
) {
    fun hasAnimationSignals(): Boolean =
        defaultAnimationType != null || defaultAnimationId != null || stateMachineId != null || soundKeys.isNotEmpty()
}

internal data class FocusedSmokePlan(
    val regularGunId: ResourceLocation,
    val explosiveGunId: ResourceLocation?,
    val attachmentIds: List<ResourceLocation>,
    val regularDisplay: FocusedSmokeDisplaySummary?,
    val explosiveDisplay: FocusedSmokeDisplaySummary?,
) {
    fun attachmentSummary(): String = attachmentIds.joinToString(",").ifBlank { "none" }
}

private data class FocusedSmokeAttachmentCandidate(
    val attachment: TACZLoadedAttachment,
    val priority: Int,
) {
    val id: ResourceLocation
        get() = attachment.id

    val typeKey: String
        get() = attachment.index.type.lowercase()
}

internal object FocusedSmokePlanner {
    fun buildPlan(snapshot: TACZRuntimeSnapshot): FocusedSmokePlan? {
        val attachments = TACZGunPackPresentation.sortedAttachments(snapshot)
        val gunCandidates = TACZGunPackPresentation.sortedGuns(snapshot).map { gun ->
            val combatData = GunCombatData.fromRawJson(gun.data.raw, gun.data)
            val displaySummary = describeGunDisplay(snapshot, gun.id)
            val compatibleAttachments = selectAttachmentsForGun(snapshot, gun.id, attachments)
            FocusedSmokeGunCandidate(
                gun = gun,
                combatData = combatData,
                displaySummary = displaySummary,
                compatibleAttachments = compatibleAttachments,
            )
        }

        val regular = gunCandidates
            .asSequence()
            .filterNot(FocusedSmokeGunCandidate::isExplosive)
            .sortedWith(
                compareByDescending<FocusedSmokeGunCandidate> { it.regularPriority }
                    .thenBy { it.gun.index.sort }
                    .thenBy { it.gun.id.toString() }
            )
            .firstOrNull()
            ?: return null

        val explosive = gunCandidates
            .filter(FocusedSmokeGunCandidate::isExplosive)
            .maxByOrNull(FocusedSmokeGunCandidate::explosivePriority)

        return FocusedSmokePlan(
            regularGunId = regular.gun.id,
            explosiveGunId = explosive?.gun?.id,
            attachmentIds = regular.compatibleAttachments.map(FocusedSmokeAttachmentCandidate::id),
            regularDisplay = regular.displaySummary,
            explosiveDisplay = explosive?.displaySummary,
        )
    }

    private fun selectAttachmentsForGun(
        snapshot: TACZRuntimeSnapshot,
        gunId: ResourceLocation,
        attachments: List<TACZLoadedAttachment>,
    ): List<FocusedSmokeAttachmentCandidate> {
        val compatible = attachments
            .asSequence()
            .filter { attachment -> TACZGunPackPresentation.allowsAttachment(snapshot, gunId, attachment.id) }
            .map { attachment ->
                FocusedSmokeAttachmentCandidate(
                    attachment = attachment,
                    priority = scoreAttachment(snapshot, attachment),
                )
            }
            .sortedWith(
                compareByDescending<FocusedSmokeAttachmentCandidate> { it.priority }
                    .thenBy { it.attachment.index.sort }
                    .thenBy { it.id.toString() }
            )
            .toList()
        val preferred = compatible
            .asSequence()
            .filter { it.priority > 0 }
            .distinctBy(FocusedSmokeAttachmentCandidate::typeKey)
            .take(MAX_RENDER_ATTACHMENT_SAMPLES)
            .toList()
        return if (preferred.isNotEmpty()) preferred else compatible.take(1)
    }

    private fun scoreAttachment(snapshot: TACZRuntimeSnapshot, attachment: TACZLoadedAttachment): Int {
        val type = attachment.index.type.lowercase()
        val displayId = TACZGunPackPresentation.resolveAttachmentDisplayId(snapshot, attachment.id)
        val raw = displayId?.let(snapshot.attachmentDisplays::get)?.raw
        var score = 0
        if (displayId != null) {
            score += 20
        }
        if (raw?.safeBoolean("scope") == true) {
            score += 1000
        }
        if (type == AttachmentType.SCOPE.serializedName) {
            score += 650
        }
        if (!raw?.safeString("adapter").isNullOrBlank()) {
            score += 500
        }
        if (raw?.safeBoolean("show_muzzle") == true) {
            score += 360
        }
        if (raw?.safeBoolean("sight") == true) {
            score += 220
        }
        if ((raw?.jsonArraySize("views") ?: 0) > 0) {
            score += 180
        }
        if ((raw?.jsonArraySize("zoom") ?: 0) > 0) {
            score += 140
        }
        if (type == AttachmentType.MUZZLE.serializedName) {
            score += 320
        }
        if (type == AttachmentType.GRIP.serializedName) {
            score += 280
        }
        if (type == AttachmentType.STOCK.serializedName) {
            score += 260
        }
        return score
    }

    fun describeGunDisplay(snapshot: TACZRuntimeSnapshot, gunId: ResourceLocation): FocusedSmokeDisplaySummary? {
        val displayId = TACZGunPackPresentation.resolveGunDisplayId(snapshot, gunId) ?: return null
        return describeDisplay(snapshot.gunDisplays[displayId])
    }

    private fun describeDisplay(definition: TACZDisplayDefinition?): FocusedSmokeDisplaySummary? {
        val raw = definition?.raw ?: return null
        val displayId = definition.id
        val sounds = raw.safeObject("sounds")
            ?.entrySet()
            ?.map { it.key }
            ?.sorted()
            .orEmpty()
        return FocusedSmokeDisplaySummary(
            displayId = displayId,
            defaultAnimationType = raw.safeString("use_default_animation"),
            defaultAnimationId = raw.safeResourceLocation("default_animation"),
            stateMachineId = raw.safeResourceLocation("state_machine"),
            soundKeys = sounds,
        )
    }

    private data class FocusedSmokeGunCandidate(
        val gun: TACZLoadedGun,
        val combatData: GunCombatData,
        val displaySummary: FocusedSmokeDisplaySummary?,
        val compatibleAttachments: List<FocusedSmokeAttachmentCandidate>,
    ) {
        val isExplosive: Boolean
            get() = combatData.bulletData.explosionData?.explode == true

        val regularPriority: Int
            get() {
                var score = 0
                if (displaySummary?.hasAnimationSignals() == true) {
                    score += 100_000
                }
                if (combatData.boltType != BoltType.MANUAL_ACTION) {
                    score += 10_000
                }
                if (compatibleAttachments.isNotEmpty()) {
                    score += 1_000
                }
                score += compatibleAttachments.sumOf(FocusedSmokeAttachmentCandidate::priority).coerceAtMost(5_000)
                return score
            }

        val explosivePriority: Int
            get() {
                val tags = buildList {
                    add(gun.id.path)
                    add(gun.index.type)
                    add(displaySummary?.displayId?.path)
                }.filterNotNull().joinToString(" ").lowercase()
                val keywordScore = when {
                    "rpg" in tags || "rocket" in tags -> 300
                    "heavy" in tags -> 220
                    "launcher" in tags || "grenade" in tags -> 160
                    else -> 0
                }
                val animationScore = if (displaySummary?.hasAnimationSignals() == true) 10 else 0
                return keywordScore + animationScore
            }
    }

    private const val MAX_RENDER_ATTACHMENT_SAMPLES: Int = 4
}

internal object FocusedSmokeRuntime {
    private const val ENABLED_PROPERTY: String = "tacz.focusedSmoke"
    private const val AUTO_WORLD_PROPERTY: String = "tacz.focusedSmoke.autoWorld"
    private const val REGULAR_GUN_PROPERTY: String = "tacz.focusedSmoke.regularGun"
    private const val WORLD_FOLDER_PROPERTY: String = "tacz.focusedSmoke.worldFolder"
    private const val WORLD_NAME_PROPERTY: String = "tacz.focusedSmoke.worldName"
    private const val WORLD_TIME_PROPERTY: String = "tacz.focusedSmoke.worldTime"
    private const val FREEZE_WORLD_TIME_PROPERTY: String = "tacz.focusedSmoke.freezeWorldTime"
    private const val CLEAR_WEATHER_PROPERTY: String = "tacz.focusedSmoke.clearWeather"
    private const val EXPLOSIVE_GUN_PROPERTY: String = "tacz.focusedSmoke.explosiveGun"
    private const val DISABLE_EXPLOSIVE_PROPERTY: String = "tacz.focusedSmoke.disableExplosive"
    private const val DISABLE_ATTACHMENTS_PROPERTY: String = "tacz.focusedSmoke.disableAttachments"
    private const val ATTACHMENTS_PROPERTY: String = "tacz.focusedSmoke.attachments"
    private const val REFIT_PREVIEW_PROPERTY: String = "tacz.focusedSmoke.refitPreview"
    private const val REFIT_ATTACHMENT_PROPERTY: String = "tacz.focusedSmoke.refitAttachment"
    private const val AUTO_AIM_PROPERTY: String = "tacz.focusedSmoke.autoAim"
    private const val PASS_AFTER_ANIMATION_PROPERTY: String = "tacz.focusedSmoke.passAfterAnimation"
    private const val PASS_AFTER_AIM_PROPERTY: String = "tacz.focusedSmoke.passAfterAim"
    private const val PASS_AFTER_REFIT_PROPERTY: String = "tacz.focusedSmoke.passAfterRefit"
    private const val REQUIRE_TRACER_FRAME_PROPERTY: String = "tacz.focusedSmoke.requireTracerFrame"
    private const val SKIP_INSPECT_PROPERTY: String = "tacz.focusedSmoke.skipInspect"
    private const val SKIP_RELOAD_PROPERTY: String = "tacz.focusedSmoke.skipReload"
    private const val REGULAR_SHOT_PITCH_PROPERTY: String = "tacz.focusedSmoke.regularShotPitch"
    private const val REGULAR_SHOT_YAW_PROPERTY: String = "tacz.focusedSmoke.regularShotYaw"
    private const val BULLET_SPEED_MULTIPLIER_PROPERTY: String = "tacz.focusedSmoke.bulletSpeedMultiplier"
    private const val TRACER_SIZE_MULTIPLIER_PROPERTY: String = "tacz.focusedSmoke.tracerSizeMultiplier"
    private const val TRACER_LENGTH_MULTIPLIER_PROPERTY: String = "tacz.focusedSmoke.tracerLengthMultiplier"
    private const val HIT_FEEDBACK_TARGET_PROPERTY: String = "tacz.focusedSmoke.hitFeedbackTarget"
    private const val SIDE_TARGETS_PROPERTY: String = "tacz.focusedSmoke.sideTargets"
    private const val DUPLICATE_GUN_PROPERTY: String = "tacz.focusedSmoke.duplicateGun"
    internal const val DUPLICATE_GUN_SLOT: Int = 2
    private const val GHOST_STRESS_PROPERTY: String = "tacz.focusedSmoke.ghostShotStress"
    private const val REAL_AMMO_PROPERTY: String = "tacz.focusedSmoke.realAmmo"
    private const val EMPTY_START_PROPERTY: String = "tacz.focusedSmoke.emptyStart"
    private const val CRAFT_PROPERTY: String = "tacz.focusedSmoke.craft"
    internal const val REAL_AMMO_FIRST_SLOT: Int = 9
    internal const val GHOST_STRESS_GUN_SLOT: Int = 3

    private val loggedKeys = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var plannedScenario: FocusedSmokePlan? = null

    @Volatile
    private var focusedPlayerId: UUID? = null

    @Volatile
    internal var serverGearReady: Boolean = false
        private set

    @Volatile
    internal var animationObserved: Boolean = false
        private set

    @Volatile
    internal var regularProjectileObserved: Boolean = false
        private set

    /** 启用命中目标时，目标是否真的受到了枪械伤害（服务端事件） */
    @Volatile
    internal var hitTargetDamaged: Boolean = false
    @Volatile
    private var hitTargetEntityId: Int = -1

    /** 未启用命中目标时恒为 true；启用时要求目标确实受到伤害 */
    internal fun hitTargetSatisfied(): Boolean = !hitFeedbackTargetEnabled || hitTargetDamaged

    @Volatile
    private var ghostStressCompleted: Boolean = false

    @Volatile
    private var rpmTestCompleted: Boolean = false

    internal fun notifyRpmTestCompleted() {
        rpmTestCompleted = true
        maybeLogPass()
    }

    /** 客户端完成 ghost shot 压力测试后调用（集成服务端与客户端同一 JVM） */
    internal fun notifyGhostStressCompleted() {
        ghostStressCompleted = true
        maybeLogPass()
    }

    @Volatile
    internal var tracerFrameObserved: Boolean = false
        private set

    @Volatile
    internal var regularGunFireCount: Int = 0
        private set

    @Volatile
    internal var audioPlaybackObserved: Boolean = false
        private set

    @Volatile
    internal var explosiveProjectileObserved: Boolean = false
        private set

    @Volatile
    internal var explosionObserved: Boolean = false
        private set

    @Volatile
    private var explosiveProjectileSeenAtMs: Long = 0L

    @Volatile
    private var passLogged: Boolean = false

    @Volatile
    private var failureReason: String? = null

    @Volatile
    private var lastAnimationDetails: String? = null

    @Volatile
    private var forcedAimActive: Boolean = false

    internal val enabled: Boolean
        get() = System.getProperty(ENABLED_PROPERTY, "false").toBoolean()

    internal val autoWorldLaunchEnabled: Boolean
        get() = System.getProperty(AUTO_WORLD_PROPERTY, "true").toBoolean()

    internal val worldFolderName: String
        get() = System.getProperty(WORLD_FOLDER_PROPERTY, "tacz_focused_smoke_auto")

    internal val worldDisplayName: String
        get() = System.getProperty(WORLD_NAME_PROPERTY, "tacz_focused_smoke_auto")

    internal val forcedWorldTime: Long?
        get() = System.getProperty(WORLD_TIME_PROPERTY)?.toLongOrNull()

    internal val freezeWorldTimeEnabled: Boolean
        get() = System.getProperty(FREEZE_WORLD_TIME_PROPERTY, if (forcedWorldTime != null) "true" else "false").toBoolean()

    internal val clearWeatherEnabled: Boolean
        get() = System.getProperty(CLEAR_WEATHER_PROPERTY, if (forcedWorldTime != null) "true" else "false").toBoolean()

    internal val forcedRegularGunId: ResourceLocation?
        get() = parseResourceLocation(System.getProperty(REGULAR_GUN_PROPERTY))

    internal val forcedExplosiveGunId: ResourceLocation?
        get() = parseResourceLocation(System.getProperty(EXPLOSIVE_GUN_PROPERTY))

    internal val disableExplosive: Boolean
        get() = System.getProperty(DISABLE_EXPLOSIVE_PROPERTY, "false").toBoolean()

    internal val disableAttachments: Boolean
        get() = System.getProperty(DISABLE_ATTACHMENTS_PROPERTY, "false").toBoolean()

    /** 逗号分隔的部件 ID，替换自动选择的部件（例如热成像瞄具）。 */
    internal val forcedAttachmentIds: List<ResourceLocation>
        get() = System.getProperty(ATTACHMENTS_PROPERTY, "")
            .split(',')
            .mapNotNull { parseResourceLocation(it.trim()) }

    internal val refitPreviewEnabled: Boolean
        get() = System.getProperty(REFIT_PREVIEW_PROPERTY, "false").toBoolean()

    internal val preferredRefitAttachmentId: ResourceLocation?
        get() = parseResourceLocation(System.getProperty(REFIT_ATTACHMENT_PROPERTY))

    internal val autoAimEnabled: Boolean
        get() = System.getProperty(AUTO_AIM_PROPERTY, "false").toBoolean()

    internal val passAfterAnimationEnabled: Boolean
        get() = System.getProperty(PASS_AFTER_ANIMATION_PROPERTY, "false").toBoolean()

    internal val passAfterAimEnabled: Boolean
        get() = System.getProperty(PASS_AFTER_AIM_PROPERTY, "false").toBoolean()

    internal val passAfterRefitEnabled: Boolean
        get() = System.getProperty(PASS_AFTER_REFIT_PROPERTY, "false").toBoolean()

    internal val skipInspectEnabled: Boolean
        get() = System.getProperty(SKIP_INSPECT_PROPERTY, "false").toBoolean()

    internal val skipReloadEnabled: Boolean
        get() = System.getProperty(SKIP_RELOAD_PROPERTY, "false").toBoolean()

    internal val requireTracerFrameEnabled: Boolean
        get() = System.getProperty(REQUIRE_TRACER_FRAME_PROPERTY, "false").toBoolean()

    internal val regularShotPitchOverride: Float?
        get() = System.getProperty(REGULAR_SHOT_PITCH_PROPERTY)?.toFloatOrNull()

    internal val regularShotYawOverride: Float?
        get() = System.getProperty(REGULAR_SHOT_YAW_PROPERTY)?.toFloatOrNull()

    /** 在 2 号快捷栏放一把与常规枪完全相同的枪，并用它完成常规射击（回归：背包中有两把相同的枪时无法开火）。 */
    internal val duplicateGunEnabled: Boolean
        get() = java.lang.Boolean.getBoolean(DUPLICATE_GUN_PROPERTY)

    /** Ghost shot 压力测试：额外放一把装满的同款枪到 3 号槽，并在常规射击后反复“疾跑→开火 / 切枪→开火” */
    /** 不使用 dummy 弹药，而是在背包放入真实弹药物品，验证换弹时消耗背包弹药的生存模式流程 */
    internal val realAmmoEnabled: Boolean
        get() = java.lang.Boolean.getBoolean(REAL_AMMO_PROPERTY)

    /** 常规枪以完全打空（弹匣 0、枪膛无弹）的状态开始，验证空仓换弹 */
    /** 放置枪械工作台、通过真实 GUI/网络流程制作一把枪，验证材料消耗与成品发放 */
    internal val craftEnabled: Boolean
        get() = java.lang.Boolean.getBoolean(CRAFT_PROPERTY)

    @Volatile
    internal var craftTablePos: net.minecraft.util.math.BlockPos? = null
        private set
    @Volatile
    internal var craftRecipe: com.tacz.legacy.common.application.gunsmith.LegacyGunSmithRecipe? = null
        private set
    @Volatile
    private var craftCompleted: Boolean = false

    @Volatile
    private var craftStructurePositions: List<net.minecraft.util.math.BlockPos> = emptyList()

    /**
     * 制作完成后在服务端线程验证多方块工作台的破坏：以生存模式挖掉离主方块最远的部位，
     * 其余部位应全部随之消失，并且只掉落一个带 BlockId 的工作台物品。
     */
    internal fun notifyCraftCompleted() {
        val server = net.minecraftforge.fml.common.FMLCommonHandler.instance().minecraftServerInstance
        val playerId = focusedPlayerId
        val mainPos = craftTablePos
        val structure = craftStructurePositions
        if (server == null || playerId == null || mainPos == null || structure.size < 2) {
            craftCompleted = true
            maybeLogPass()
            return
        }
        server.addScheduledTask {
            val player = server.playerList.getPlayerByUUID(playerId)
            if (player == null) {
                markFailure("craft_break_player_missing")
                return@addScheduledTask
            }
            val world = player.serverWorld
            val searchBox = net.minecraft.util.math.AxisAlignedBB(mainPos).grow(3.0)
            val dropsBefore = world.getEntitiesWithinAABB(net.minecraft.entity.item.EntityItem::class.java, searchBox).size
            player.interactionManager.tryHarvestBlock(structure.last())
            val drops = world.getEntitiesWithinAABB(net.minecraft.entity.item.EntityItem::class.java, searchBox)
                .filter { it.item.item === com.tacz.legacy.common.item.LegacyItems.GUN_SMITH_TABLE }
            val remaining = structure.filterNot { world.isAirBlock(it) }
            val creative = player.capabilities.isCreativeMode
            log("CRAFT_TABLE_BREAK broken=${structure.last()} remaining=$remaining tableDrops=${drops.size} dropsBefore=$dropsBefore creative=$creative")
            if (remaining.isNotEmpty()) {
                markFailure("craft_table_break_incomplete")
                return@addScheduledTask
            }
            if (!creative && drops.size != 1) {
                markFailure("craft_table_break_drops_${drops.size}")
                return@addScheduledTask
            }
            craftCompleted = true
            maybeLogPass()
        }
    }

    internal val emptyStartEnabled: Boolean
        get() = java.lang.Boolean.getBoolean(EMPTY_START_PROPERTY)

    internal val ghostShotStressEnabled: Boolean
        get() = java.lang.Boolean.getBoolean(GHOST_STRESS_PROPERTY)

    /** 按住开火键一段时间，记录服务端收到的射击时间戳，用来核对实际射速 */
    internal val rpmTestEnabled: Boolean
        get() = java.lang.Boolean.getBoolean("tacz.focusedSmoke.rpmTest")

    internal val hitFeedbackTargetEnabled: Boolean
        get() = System.getProperty(HIT_FEEDBACK_TARGET_PROPERTY, "false").toBoolean()

    /** 정면을 비켜 양옆에 세워 둘 무적 좀비 피그맨 수(열화상 렌즈 영역 밖 확인용, 기본 0). */
    internal val sideTargetCount: Int
        get() = (System.getProperty(SIDE_TARGETS_PROPERTY, "0").toIntOrNull() ?: 0).coerceIn(0, 16)

    internal val bulletSpeedMultiplier: Float
        get() = parsePositiveFloatProperty(BULLET_SPEED_MULTIPLIER_PROPERTY)

    internal val tracerSizeMultiplier: Float
        get() = parsePositiveFloatProperty(TRACER_SIZE_MULTIPLIER_PROPERTY)

    internal val tracerLengthMultiplier: Float
        get() = parsePositiveFloatProperty(TRACER_LENGTH_MULTIPLIER_PROPERTY)

    internal val isForcedAimActive: Boolean
        get() = enabled && forcedAimActive

    internal fun setForcedAimActive(active: Boolean) {
        forcedAimActive = enabled && active
    }

    @Synchronized
    internal fun currentPlan(snapshot: TACZRuntimeSnapshot = TACZGunPackRuntimeRegistry.getSnapshot()): FocusedSmokePlan? {
        if (!enabled) {
            return null
        }
        val cached = plannedScenario
        if (cached != null) {
            return cached
        }
        val built = FocusedSmokePlanner.buildPlan(snapshot)?.let { applyOverrides(snapshot, it) }
        if (built == null) {
            logOnce("plan-missing", "FAIL reason=no_regular_gun_plan")
        }
        plannedScenario = built
        return built
    }

    @Synchronized
    internal fun resetScenarioState() {
        plannedScenario = null
        focusedPlayerId = null
        serverGearReady = false
        animationObserved = false
        regularProjectileObserved = false
        hitTargetDamaged = false
        hitTargetEntityId = -1
        tracerFrameObserved = false
        regularGunFireCount = 0
        audioPlaybackObserved = false
        explosiveProjectileObserved = false
        explosionObserved = false
        explosiveProjectileSeenAtMs = 0L
        passLogged = false
        failureReason = null
        lastAnimationDetails = null
        forcedAimActive = false
        loggedKeys.clear()
    }

    private fun applyOverrides(snapshot: TACZRuntimeSnapshot, plan: FocusedSmokePlan): FocusedSmokePlan {
        var updatedPlan = plan
        if (disableAttachments && updatedPlan.attachmentIds.isNotEmpty()) {
            logOnce("attachments-disabled", "ATTACHMENTS_DISABLED for_focused_smoke")
            updatedPlan = updatedPlan.copy(attachmentIds = emptyList())
        }

        forcedRegularGunId?.let { forcedRegular ->
            if (!snapshot.guns.containsKey(forcedRegular)) {
                logOnce("forced-regular-missing", "REGULAR_OVERRIDE_MISSING gun=$forcedRegular")
            } else {
                logOnce("forced-regular-using", "REGULAR_OVERRIDE gun=$forcedRegular")
                updatedPlan = updatedPlan.copy(
                    regularGunId = forcedRegular,
                    attachmentIds = emptyList(),
                    regularDisplay = FocusedSmokePlanner.describeGunDisplay(snapshot, forcedRegular),
                )
            }
        }

        val forcedAttachments = forcedAttachmentIds
        if (forcedAttachments.isNotEmpty()) {
            logOnce("forced-attachments", "ATTACHMENTS_OVERRIDE ids=${forcedAttachments.joinToString(",")}")
            updatedPlan = updatedPlan.copy(attachmentIds = forcedAttachments)
        }

        if (disableExplosive) {
            if (updatedPlan.explosiveGunId != null) {
                logOnce("explosive-disabled", "EXPLOSIVE_DISABLED for_focused_smoke")
            }
            return updatedPlan.copy(explosiveGunId = null, explosiveDisplay = null)
        }

        val forcedExplosive = forcedExplosiveGunId ?: return updatedPlan
        if (!snapshot.guns.containsKey(forcedExplosive)) {
            logOnce("forced-explosive-missing", "EXPLOSIVE_OVERRIDE_MISSING gun=$forcedExplosive")
            return updatedPlan
        }
        logOnce("forced-explosive-using", "EXPLOSIVE_OVERRIDE gun=$forcedExplosive")
        return updatedPlan.copy(
            explosiveGunId = forcedExplosive,
            explosiveDisplay = FocusedSmokePlanner.describeGunDisplay(snapshot, forcedExplosive),
        )
    }

    private fun parseResourceLocation(value: String?): ResourceLocation? {
        if (value.isNullOrBlank()) {
            return null
        }
        return runCatching { ResourceLocation(value.trim()) }.getOrNull()
    }

    private fun parsePositiveFloatProperty(name: String): Float {
        val rawValue = System.getProperty(name)?.toFloatOrNull() ?: return 1.0f
        if (!rawValue.isFinite() || rawValue <= 0.0f) {
            return 1.0f
        }
        return rawValue
    }

    internal fun rememberFocusedPlayer(player: EntityPlayerMP) {
        if (!enabled) {
            return
        }
        focusedPlayerId = player.uniqueID
    }

    internal fun markAnimationObserved(details: String) {
        if (!enabled) {
            return
        }
        animationObserved = true
        lastAnimationDetails = details
        logOnce("animation-observed", "ANIMATION_OBSERVED $details")
        if (passAfterAnimationEnabled) {
            forcePass("animation_only")
            return
        }
        maybeLogPass()
    }

    internal fun markLeftClickSuppressed(details: String) {
        if (!enabled) {
            return
        }
        logOnce("left-click-suppressed", "LEFT_CLICK_SUPPRESSED $details")
    }

    internal fun markRegularShootResult(result: String, gunId: ResourceLocation) {
        if (!enabled) {
            return
        }
        log("REGULAR_SHOOT_RESULT gun=$gunId result=$result")
    }

    internal fun markTracerFrameObserved(details: String) {
        if (!enabled) {
            return
        }
        tracerFrameObserved = true
        logOnce("tracer-frame-observed", "TRACER_FRAME_OBSERVED $details")
        maybeLogPass()
    }

    internal fun markAudioPlaybackObserved(details: String = "") {
        if (!enabled) {
            return
        }
        audioPlaybackObserved = true
        logOnce("audio-playback", "AUDIO_PLAYBACK_OBSERVED $details".trim())
    }

    internal fun expectedRegularFireCount(): Int = 1

    internal fun hasObservedExpectedRegularFireCount(): Boolean =
        regularGunFireCount >= expectedRegularFireCount()

    internal fun markExplosiveShootResult(result: String, gunId: ResourceLocation) {
        if (!enabled) {
            return
        }
        log("EXPLOSIVE_SHOOT_RESULT gun=$gunId result=$result")
    }

    internal fun markFailure(reason: String) {
        if (!enabled || failureReason != null) {
            return
        }
        failureReason = reason
        log("FAIL reason=$reason")
    }

    internal fun hasFailed(): Boolean = failureReason != null

    internal fun hasPassed(): Boolean = passLogged

    internal fun forcePass(mode: String) {
        if (!enabled || passLogged) {
            return
        }
        passLogged = true
        val plan = plannedScenario
        val attachment = plan?.attachmentSummary() ?: "skipped"
        val explosive = plan?.explosiveGunId?.toString() ?: "skipped"
        log(
            "PASS mode=$mode animation=$animationObserved projectile=$regularProjectileObserved " +
                "explosion=${plan?.explosiveGunId == null || explosionObserved} regularGun=${plan?.regularGunId ?: "unknown"} " +
                "explosiveGun=$explosive attachment=$attachment"
        )
    }

    internal fun statusSummary(): String {
        val plan = plannedScenario
        return buildString {
            append("enabled=").append(enabled)
            append(", gear=").append(serverGearReady)
            append(", animation=").append(animationObserved)
            append(", projectile=").append(regularProjectileObserved)
            append(", tracerFrame=").append(tracerFrameObserved)
            append(", explosion=").append(explosionObserved)
            append(", plan=").append(plan?.regularGunId ?: "<none>")
            plan?.explosiveGunId?.let { append("/").append(it) }
            failureReason?.let { append(", failure=").append(it) }
        }
    }

    private fun maybeLogPass() {
        if (!enabled || passLogged) {
            return
        }
        val plan = plannedScenario ?: return
        // 第三人称下不渲染第一人称枪械动画，不要求观察到动画
        val animationReady = animationObserved || Integer.getInteger("tacz.focusedSmoke.thirdPersonView", 0) != 0
        if (!animationReady || !regularProjectileObserved || !hitTargetSatisfied()) {
            return
        }
        if (ghostShotStressEnabled && !ghostStressCompleted) {
            return
        }
        if (rpmTestEnabled && !rpmTestCompleted) {
            return
        }
        if (craftEnabled && !craftCompleted) {
            return
        }
        if (multipartTestEnabled && !multipartCompleted) {
            return
        }
        if (srpBeckonTestEnabled && !srpBeckonCompleted) {
            return
        }
        if (requireTracerFrameEnabled && !tracerFrameObserved) {
            return
        }
        if (plan.explosiveGunId != null && !explosionObserved) {
            return
        }
        passLogged = true
        val attachment = plan.attachmentSummary()
        val explosive = plan.explosiveGunId?.toString() ?: "skipped"
        log("PASS animation=true projectile=true explosion=${plan.explosiveGunId == null || explosionObserved} regularGun=${plan.regularGunId} explosiveGun=$explosive attachment=$attachment")
    }

    private fun log(message: String) {
        TACZLegacy.logger.info("[FocusedSmoke] {}", message)
    }

    /** 총소리 어그로가 실제로 몹을 자극했을 때(원작 GunSoundAngerEvent) 한 번 기록. */
    internal fun markGunSoundAnger(neutral: Int, hostile: Int) {
        if (enabled && (neutral > 0 || hostile > 0)) {
            logOnce("gun-sound-anger", "GUN_SOUND_ANGER neutral=$neutral hostile=$hostile")
        }
    }

    private fun logOnce(key: String, message: String) {
        if (loggedKeys.add(key)) {
            log(message)
        }
    }

    private fun matchesFocusedPlayer(entityId: UUID?): Boolean {
        val expected = focusedPlayerId ?: return false
        return entityId == expected
    }

    private fun prepareSmokeGear(player: EntityPlayerMP, plan: FocusedSmokePlan) {
        if (java.lang.Boolean.getBoolean("tacz.focusedSmoke.gunShowTest")) {
            // 副手放一把手枪，第三人称下应挂在腰间（display 的 offhand_show）
            player.setHeldItem(net.minecraft.util.EnumHand.OFF_HAND, createGunStack(ResourceLocation("tacz", "glock_17")))
        }
        if (java.lang.Boolean.getBoolean("tacz.focusedSmoke.fovTest")) {
            // 速度 II：原版会因移动速度属性放大视野，持枪时应被固定
            player.addPotionEffect(net.minecraft.potion.PotionEffect(net.minecraft.init.MobEffects.SPEED, 20 * 600, 1))
        }
        val regularStack = createGunStack(plan.regularGunId)
        if (plan.attachmentIds.isNotEmpty()) {
            val iGun = regularStack.item as? IGun
            plan.attachmentIds.forEach { attachmentId ->
                val attachmentStack = ItemStack(LegacyItems.ATTACHMENT)
                LegacyItems.ATTACHMENT.setAttachmentId(attachmentStack, attachmentId)
                iGun?.installAttachment(regularStack, attachmentStack)
            }
        }
        player.inventory.setInventorySlotContents(0, regularStack)
        if (craftEnabled) {
            prepareCraftScenario(player)
        }
        if (emptyStartEnabled) {
            (regularStack.item as? IGun)?.let { gun ->
                gun.setCurrentAmmoCount(regularStack, 0)
                gun.setBulletInBarrel(regularStack, false)
            }
        }
        if (realAmmoEnabled) {
            regularStack.tagCompound?.removeTag(IGun.DUMMY_AMMO_TAG)
            val ammoId = GunDataAccessor.getGunData(plan.regularGunId)?.ammoId
            if (ammoId != null) {
                // 放两组真实弹药（每组按该弹药的最大堆叠数），用于验证换弹消耗
                repeat(2) { index ->
                    val ammoStack = ItemStack(LegacyItems.AMMO)
                    LegacyItems.AMMO.setAmmoId(ammoStack, ammoId)
                    ammoStack.count = ammoStack.maxStackSize
                    player.inventory.setInventorySlotContents(REAL_AMMO_FIRST_SLOT + index, ammoStack)
                }
            }
        }
        if (ghostShotStressEnabled) {
            player.inventory.setInventorySlotContents(GHOST_STRESS_GUN_SLOT, regularStack.copy())
        }
        if (duplicateGunEnabled) {
            // 复制品去掉 dummy 弹药，和从创造栏/工作台得到的普通枪一致
            val duplicate = regularStack.copy()
            duplicate.tagCompound?.removeTag(IGun.DUMMY_AMMO_TAG)
            player.inventory.setInventorySlotContents(DUPLICATE_GUN_SLOT, duplicate)
            // 0 号槽的枪打空（弹匣与枪膛都没有子弹），复现“同款枪打空后切到另一把同款枪”
            (regularStack.item as? IGun)?.let { emptiedGun ->
                emptiedGun.setCurrentAmmoCount(regularStack, 0)
                emptiedGun.setBulletInBarrel(regularStack, false)
                if (emptiedGun.useDummyAmmo(regularStack)) {
                    emptiedGun.setDummyAmmoAmount(regularStack, 0)
                }
            }
        }

        plan.explosiveGunId?.let { explosiveGunId ->
            player.inventory.setInventorySlotContents(1, createGunStack(explosiveGunId, fullyLoaded = true))
        }

        player.inventory.markDirty()
        player.inventoryContainer.detectAndSendChanges()
        if (sideTargetCount > 0) {
            spawnSideTargets(player, sideTargetCount)
        }
        if (hitFeedbackTargetEnabled) {
            spawnHitFeedbackTarget(player, plan.regularGunId)
        }
        applyWorldVisualOverrides(player.server)
        logCaptureOverrides()
        // 截图用：调整俯仰角（例如朝地面射击看弹孔与命中粒子）
        System.getProperty("tacz.focusedSmoke.lookPitch")?.toFloatOrNull()?.let { pitch ->
            player.connection.setPlayerLocation(player.posX, player.posY, player.posZ, player.rotationYaw, pitch.coerceIn(-90f, 90f))
        }
        serverGearReady = true
        val attachmentText = plan.attachmentSummary()
        logOnce(
            "server-gear-ready",
            "SERVER_GEAR_READY regularGun=${plan.regularGunId} explosiveGun=${plan.explosiveGunId ?: "none"} attachment=$attachmentText"
        )
    }

    private fun prepareCraftScenario(player: EntityPlayerMP) {
        // 截图用：可指定工作台类型（例如 tacz:ammo_workbench），此时取该工作台的第一个配方
        val overrideBlockId = System.getProperty("tacz.focusedSmoke.craftBlockId")?.takeIf { it.isNotBlank() }?.let(::ResourceLocation)
        val blockId = overrideBlockId ?: com.tacz.legacy.api.DefaultAssets.DEFAULT_BLOCK_ID
        val recipe = com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime.visibleRecipes(
            blockId = blockId,
            selectedTab = null,
            selectedNamespaces = emptySet(),
            searchText = "",
            heldStack = ItemStack.EMPTY,
            byHandOnly = false,
        ).firstOrNull { candidate ->
            (overrideBlockId != null || candidate.result.item is IGun) && candidate.materials.isNotEmpty() &&
                candidate.materials.all { it.ingredient.getMatchingStacks().isNotEmpty() }
        }
        if (recipe == null) {
            markFailure("craft_no_recipe")
            return
        }
        // 发放刚好够用的材料
        recipe.materials.forEach { material ->
            var remaining = material.count
            val template = material.ingredient.getMatchingStacks().first()
            while (remaining > 0) {
                val give = template.copy()
                give.count = minOf(remaining, give.maxStackSize)
                remaining -= give.count
                player.inventory.addItemStackToInventory(give)
            }
        }
        val look = player.horizontalFacing
        val pos = player.position.offset(look, 2)
        // 与玩家手动放置相同：通过 getStateForPlacement 决定朝向
        val block = com.tacz.legacy.common.block.LegacyBlocks.GUN_SMITH_TABLE
        var placedState = block.getStateForPlacement(
            player.serverWorld, pos, net.minecraft.util.EnumFacing.UP, 0.5f, 1.0f, 0.5f, 0, player, net.minecraft.util.EnumHand.MAIN_HAND,
        )
        // 截图用：强制工作台朝向
        System.getProperty("tacz.focusedSmoke.placeFacing")?.let(net.minecraft.util.EnumFacing::byName)?.let { forced ->
            placedState = placedState.withProperty(com.tacz.legacy.common.block.LegacyGunSmithTableBlock.FACING, forced)
        }
        player.serverWorld.setBlockState(pos, placedState)
        // 与物品放置相同：由 onBlockPlacedBy 放置多方块工作台的附属方块
        block.onBlockPlacedBy(player.serverWorld, pos, placedState, player, ItemStack.EMPTY)
        if (overrideBlockId != null) {
            (player.serverWorld.getTileEntity(pos) as? com.tacz.legacy.common.block.entity.GunSmithTableTileEntity)?.blockId = overrideBlockId
        }
        val placedFacing = placedState.getValue(com.tacz.legacy.common.block.LegacyGunSmithTableBlock.FACING)
        val structure = block.structurePositions(pos, placedFacing)
        craftStructurePositions = structure
        for (partPos in structure) {
            val partState = player.serverWorld.getBlockState(partPos)
            // 每个部位都应是普通的完整方块碰撞箱
            val collision = partState.getCollisionBoundingBox(player.serverWorld, partPos)
            log("CRAFT_TABLE_PART pos=$partPos state=$partState fullCollision=${collision == net.minecraft.block.Block.FULL_BLOCK_AABB}")
            if (partState.block !== block || collision != net.minecraft.block.Block.FULL_BLOCK_AABB) {
                markFailure("craft_table_part_invalid")
            }
        }
        val frontView = java.lang.Boolean.getBoolean("tacz.focusedSmoke.frontView")
        if ((java.lang.Boolean.getBoolean("tacz.focusedSmoke.topDownView") || frontView) && structure.size > 1) {
            // 截图用：在工作台宽度方向两端外侧放与结构等高的金块柱，模型应正好夹在两列金块之间
            val side = placedFacing.rotateY()
            for (dy in 0 until block.layout.height) {
                player.serverWorld.setBlockState(pos.offset(side.opposite).up(dy), net.minecraft.init.Blocks.GOLD_BLOCK.defaultState)
                player.serverWorld.setBlockState(pos.offset(side, block.layout.width).up(dy), net.minecraft.init.Blocks.GOLD_BLOCK.defaultState)
            }
        }
        if (frontView) {
            // 截图用：站在工作台正前方 4 格处平视
            val side = placedFacing.rotateY()
            val centerX = pos.x + 0.5 + side.xOffset * (block.layout.width - 1) * 0.5 - placedFacing.xOffset * 4.0
            val centerZ = pos.z + 0.5 + side.zOffset * (block.layout.width - 1) * 0.5 - placedFacing.zOffset * 4.0
            player.connection.setPlayerLocation(centerX, pos.y.toDouble(), centerZ, placedFacing.horizontalAngle, 10.0f)
        }
        if (java.lang.Boolean.getBoolean("tacz.focusedSmoke.topDownView")) {
            // 截图用：把玩家移到工作台正上方，面朝南并垂直向下看（屏幕上方 = 南）
            player.connection.setPlayerLocation(pos.x + 0.5, pos.y + 7.0, pos.z + 0.5, 0.0f, 90.0f)
            player.capabilities.isFlying = true
            player.sendPlayerAbilities()
        }
        log("CRAFT_TABLE_PLACED facing=${placedState.getValue(com.tacz.legacy.common.block.LegacyGunSmithTableBlock.FACING)} playerFacing=${player.horizontalFacing}")
        craftTablePos = pos
        craftRecipe = recipe
        log("CRAFT_READY recipe=${recipe.id} result=${(recipe.result.item as? IGun)?.getGunId(recipe.result) ?: recipe.result.item.registryName} materials=${recipe.materials.size} pos=$pos")
    }

    private fun logCaptureOverrides() {
        val bulletSpeed = bulletSpeedMultiplier
        val tracerSize = tracerSizeMultiplier
        val tracerLength = tracerLengthMultiplier
        if (bulletSpeed == 1.0f && tracerSize == 1.0f && tracerLength == 1.0f) {
            return
        }
        logOnce(
            "capture-overrides",
            "TRACER_CAPTURE_OVERRIDES bulletSpeedMultiplier=$bulletSpeed tracerSizeMultiplier=$tracerSize tracerLengthMultiplier=$tracerLength"
        )
    }

    private fun applyWorldVisualOverrides(server: MinecraftServer) {
        val forcedTime = forcedWorldTime
        val freezeTime = freezeWorldTimeEnabled
        val clearWeather = clearWeatherEnabled
        if (forcedTime == null && !clearWeather) {
            return
        }
        server.worlds
            .asSequence()
            .filterNotNull()
            .forEach { world ->
                if (forcedTime != null) {
                    world.setWorldTime(forcedTime)
                    world.gameRules.setOrCreateGameRule("doDaylightCycle", (!freezeTime).toString())
                }
                if (clearWeather) {
                    world.worldInfo.setCleanWeatherTime(Int.MAX_VALUE)
                    world.worldInfo.setRainTime(0)
                    world.worldInfo.setRaining(false)
                    world.worldInfo.setThunderTime(0)
                    world.worldInfo.setThundering(false)
                    world.gameRules.setOrCreateGameRule("doWeatherCycle", "false")
                }
                logOnce(
                    "world-visual-${world.provider.dimension}",
                    "WORLD_VISUAL_OVERRIDES dimension=${world.provider.dimension} worldTime=${forcedTime ?: "unchanged"} freezeTime=$freezeTime clearWeather=$clearWeather"
                )
            }
    }

    /** 枪械巡检用的枪。 */
    internal fun createSweepGunStack(gunId: ResourceLocation, fullyLoaded: Boolean): ItemStack = createGunStack(gunId, fullyLoaded)

    private fun createGunStack(gunId: ResourceLocation, fullyLoaded: Boolean = false): ItemStack {
        val stack = ItemStack(LegacyItems.MODERN_KINETIC_GUN)
        val iGun = stack.item as IGun
        val gunData = GunDataAccessor.getGunData(gunId)
        val ammoAmount = gunData?.ammoAmount?.coerceAtLeast(1) ?: 1
        // 常规枪少装一发，保证换弹流程一定会被触发（单发装填的枪从 0 发开始）；爆炸物直接装满
        val initialAmmo = if (fullyLoaded) ammoAmount else ammoAmount - 1
        iGun.setGunId(stack, gunId)
        iGun.setCurrentAmmoCount(stack, initialAmmo)
        iGun.setDummyAmmoAmount(stack, (ammoAmount * 8).coerceAtLeast(96))
        val fireMode = gunData?.fireModesSet?.firstOrNull()?.let(::parseFireMode) ?: FireMode.UNKNOWN
        iGun.setFireMode(stack, fireMode)
        if ((gunData?.boltType ?: BoltType.OPEN_BOLT) != BoltType.OPEN_BOLT) {
            iGun.setBulletInBarrel(stack, true)
        }
        // 与创造栏/工作台产出的枪一致：带默认原厂配件
        com.tacz.legacy.common.item.VirtualOemAttachment.installDefaults(stack)
        return stack
    }

    // ---- 多部件实体伤害测试：对末影龙打一发（可穿透的）子弹和一次爆炸，确认每次只结算一次伤害 ----

    private val multipartTestEnabled: Boolean
        get() = java.lang.Boolean.getBoolean("tacz.focusedSmoke.multipartTest")

    @Volatile
    private var multipartCompleted: Boolean = false
    private var multipartStep: Int = 0
    private var multipartTicks: Int = 0
    private var multipartDragon: net.minecraft.entity.boss.EntityDragon? = null
    private var multipartHealthBefore: Float = 0.0f

    @SubscribeEvent
    fun onServerTickMultipart(event: net.minecraftforge.fml.common.gameevent.TickEvent.ServerTickEvent) {
        if (!enabled || !multipartTestEnabled || multipartCompleted || !serverGearReady ||
            event.phase != net.minecraftforge.fml.common.gameevent.TickEvent.Phase.END
        ) {
            return
        }
        val server = net.minecraftforge.fml.common.FMLCommonHandler.instance().minecraftServerInstance ?: return
        val player = focusedPlayerId?.let(server.playerList::getPlayerByUUID) ?: return
        val world = player.serverWorld
        multipartTicks++
        multipartDragon?.let { dragon -> layoutDragonParts(dragon, player) }
        when (multipartStep) {
            0 -> {
                val look = player.lookVec
                val horizontal = net.minecraft.util.math.Vec3d(look.x, 0.0, look.z).normalize()
                // NoAI 时末影龙不会更新部件位置（主世界的悬停 AI 又会算出 NaN 坐标），由测试每 tick 手动摆放部件
                val dragon = net.minecraft.entity.boss.EntityDragon(world).apply {
                    setNoAI(true)
                    // 模拟没有无敌帧的模组生物（寄生虫模组等）：部件转发的每次伤害都会全额生效
                    if (java.lang.Boolean.getBoolean("tacz.focusedSmoke.multipartNoIframes")) {
                        maxHurtResistantTime = 0
                    }
                    setLocationAndAngles(player.posX + horizontal.x * 14.0, player.posY + 2.0, player.posZ + horizontal.z * 14.0, player.rotationYaw + 180.0f, 0.0f)
                }
                world.spawnEntity(dragon)
                multipartDragon = dragon
                multipartStep = 1
                multipartTicks = 0
            }
            1 -> if (multipartTicks >= 20) {
                val dragon = multipartDragon ?: return markFailure("multipart_dragon_missing")
                val body = dragon.dragonPartBody
                log("MULTIPART_DRAGON health=${dragon.health} parts=${dragon.parts.orEmpty().joinToString { "${(it as? net.minecraft.entity.MultiPartEntityPart)?.partName}@%.1f,%.1f,%.1f".format(it.posX, it.posY, it.posZ) }}")
                val gunId = plannedScenario?.regularGunId ?: return markFailure("multipart_no_gun")
                val gunData = GunDataAccessor.getGunData(gunId) ?: return markFailure("multipart_no_gun_data")
                val bullet = com.tacz.legacy.common.entity.EntityKineticBullet(world, player, gunData.bulletData, gunId, gunId, gunData.ammoId ?: return markFailure("multipart_no_ammo"), false)
                // 模拟高穿透弹药：穿透次数足够时子弹会穿过多个重叠的部件
                val pierce = System.getProperty("tacz.focusedSmoke.multipartPierce", "10").toInt()
                com.tacz.legacy.common.entity.EntityKineticBullet::class.java.getDeclaredField("pierce").apply { isAccessible = true }.setInt(bullet, pierce)
                val bodyCenter = net.minecraft.util.math.Vec3d(body.posX, body.posY + body.height * 0.5, body.posZ)
                val dir = bodyCenter.subtract(bullet.posX, bullet.posY, bullet.posZ).normalize()
                bullet.shoot(dir.x, dir.y, dir.z, gunData.bulletData.speed, 0.0f)
                multipartHealthBefore = dragon.health
                world.spawnEntity(bullet)
                log("MULTIPART_BULLET_FIRED gun=$gunId damage=${gunData.bulletData.damage} pierce=$pierce")
                multipartStep = 2
                multipartTicks = 0
            }
            2 -> if (multipartTicks >= 20) {
                val dragon = multipartDragon ?: return markFailure("multipart_dragon_missing")
                val bulletDrop = multipartHealthBefore - dragon.health
                log("MULTIPART_BULLET_RESULT healthDrop=${"%.2f".format(bulletDrop)}")
                dragon.hurtResistantTime = 0
                multipartHealthBefore = dragon.health
                val body = dragon.dragonPartBody
                com.tacz.legacy.common.entity.LegacyProjectileExplosionHelper.createExplosion(
                    owner = player, exploder = player,
                    x = body.posX, y = body.posY + body.height * 0.5, z = body.posZ,
                    damage = 20.0f, radius = 4.0f, knockback = false, destroyBlock = false,
                )
                multipartStep = 3
                multipartTicks = 0
            }
            3 -> if (multipartTicks >= 2) {
                val dragon = multipartDragon ?: return markFailure("multipart_dragon_missing")
                val explosionDrop = multipartHealthBefore - dragon.health
                log("MULTIPART_EXPLOSION_RESULT damage=20 healthDrop=${"%.2f".format(explosionDrop)}")
                dragon.setDead()
                multipartStep = 4
                multipartTicks = 0
            }
            4 -> if (multipartTicks >= 5) {
                // 寄生虫模组 Beckon 等：部件是直接继承 Entity、持有 parent 字段的独立实体（EntityBody）
                val look = player.lookVec
                val horizontal = net.minecraft.util.math.Vec3d(look.x, 0.0, look.z).normalize()
                val host = net.minecraft.entity.monster.EntityPigZombie(world).apply {
                    setNoAI(true)
                    maxHurtResistantTime = 0
                    setLocationAndAngles(player.posX + horizontal.x * 12.0, player.posY, player.posZ + horizontal.z * 12.0, 0.0f, 0.0f)
                    getEntityAttribute(net.minecraft.entity.SharedMonsterAttributes.MAX_HEALTH).baseValue = 200.0
                    health = 200.0f
                }
                world.spawnEntity(host)
                val start = net.minecraft.util.math.Vec3d(player.posX, player.posY + player.eyeHeight, player.posZ)
                val hostCenter = net.minecraft.util.math.Vec3d(host.posX, host.posY + host.height * 0.5, host.posZ)
                val dir = hostCenter.subtract(start).normalize()
                val parts = listOf(5.0, 7.0, 9.0).map { distance ->
                    val point = start.add(dir.scale(distance))
                    SmokeBodyPart(world).apply {
                        parent = host
                        setPosition(point.x, point.y - 0.5, point.z)
                    }.also(world::spawnEntity)
                }
                multipartBodyParts = parts
                multipartHost = host
                val gunId = plannedScenario?.regularGunId ?: return markFailure("multipart_no_gun")
                val gunData = GunDataAccessor.getGunData(gunId) ?: return markFailure("multipart_no_gun_data")
                val bullet = com.tacz.legacy.common.entity.EntityKineticBullet(world, player, gunData.bulletData, gunId, gunId, gunData.ammoId ?: return markFailure("multipart_no_ammo"), false)
                val pierce = System.getProperty("tacz.focusedSmoke.multipartPierce", "10").toInt()
                com.tacz.legacy.common.entity.EntityKineticBullet::class.java.getDeclaredField("pierce").apply { isAccessible = true }.setInt(bullet, pierce)
                val bulletDir = hostCenter.subtract(bullet.posX, bullet.posY, bullet.posZ).normalize()
                bullet.shoot(bulletDir.x, bulletDir.y, bulletDir.z, gunData.bulletData.speed, 0.0f)
                multipartHealthBefore = host.health
                world.spawnEntity(bullet)
                multipartStep = 5
                multipartTicks = 0
            }
            5 -> if (multipartTicks >= 20) {
                val host = multipartHost ?: return markFailure("multipart_host_missing")
                val drop = multipartHealthBefore - host.health
                log("MULTIPART_BODY_PART_RESULT parts=${multipartBodyParts.size} healthDrop=${"%.2f".format(drop)}")
                multipartBodyParts.forEach { it.setDead() }
                host.setDead()
                multipartCompleted = true
                maybeLogPass()
            }
        }
    }

    // ---- 枪械展示柜测试：在面前放两个相连的展示柜，用真实的右键交互放入物品并切换锁定 ----

    private var displayCaseDone: Boolean = false
    private var displayCaseTicks: Int = 0

    @SubscribeEvent
    fun onServerTickDisplayCase(event: net.minecraftforge.fml.common.gameevent.TickEvent.ServerTickEvent) {
        if (!enabled || displayCaseDone || !serverGearReady || !java.lang.Boolean.getBoolean("tacz.focusedSmoke.displayCaseTest") ||
            event.phase != net.minecraftforge.fml.common.gameevent.TickEvent.Phase.END
        ) {
            return
        }
        if (++displayCaseTicks < 20) {
            return
        }
        displayCaseDone = true
        val server = net.minecraftforge.fml.common.FMLCommonHandler.instance().minecraftServerInstance ?: return
        val player = focusedPlayerId?.let(server.playerList::getPlayerByUUID) ?: return
        val world = player.serverWorld
        val block = com.tacz.legacy.common.block.LegacyBlocks.GUN_DISPLAY_CASE
        val front = player.horizontalFacing
        val facing = front.opposite
        // 放在视线上方一格，避免被第一人称手持枪挡住
        val base = net.minecraft.util.math.BlockPos(player.posX, player.posY + 2.0, player.posZ).offset(front, 3)
        val right = base.offset(com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock.rightOf(facing))
        val caseLocked = com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock.LOCKED
        world.setBlockState(base, block.defaultState.withProperty(com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock.FACING, facing).withProperty(caseLocked, false), 3)
        // 其余展示柜按玩家的方式放置：点击已有展示柜的侧面会相连，潜行放置不相连
        val heldBeforePlacing = player.heldItemMainhand.copy()
        fun placeCase(clickedPos: net.minecraft.util.math.BlockPos, sneak: Boolean): Boolean {
            val stack = net.minecraft.item.ItemStack(LegacyItems.GUN_DISPLAY_CASE)
            player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, stack)
            player.isSneaking = sneak
            val side = com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock.rightOf(facing)
            val result = stack.onItemUse(player, world, clickedPos, net.minecraft.util.EnumHand.MAIN_HAND, side, 0.5f, 0.5f, 0.5f)
            player.isSneaking = false
            return result == net.minecraft.util.EnumActionResult.SUCCESS
        }
        val extra = right.offset(com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock.rightOf(facing))
        val placedRight = placeCase(base, sneak = false)
        val placedExtra = placeCase(right, sneak = true)
        player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, heldBeforePlacing)
        for (pos in listOf(right, extra)) {
            world.setBlockState(pos, world.getBlockState(pos).withProperty(caseLocked, false), 3)
        }
        val rightActual = world.getBlockState(right).getActualState(world, right)
        val extraLinked = rightActual.getValue(com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock.RIGHT) ||
            world.getBlockState(extra).getActualState(world, extra).getValue(com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock.LEFT)
        val gunId = plannedScenario?.regularGunId ?: return markFailure("display_case_no_gun")
        val savedMain = player.heldItemMainhand.copy()
        // 方块内命中坐标：正面朝向 facing 的背板前表面，u 从正面看左→右
        fun hitFor(slot: Int): Triple<Float, Float, Float> {
            val u = (slot % 4 + 0.5f) / 4f
            val y = (slot / 4 + 0.5f) / 4f
            val d = 13f / 16f
            return when (facing) {
                net.minecraft.util.EnumFacing.SOUTH -> Triple(1f - u, y, 1f - d)
                net.minecraft.util.EnumFacing.EAST -> Triple(1f - d, y, u)
                net.minecraft.util.EnumFacing.WEST -> Triple(d, y, 1f - u)
                else -> Triple(u, y, d)
            }
        }
        fun click(pos: net.minecraft.util.math.BlockPos, slot: Int, stack: net.minecraft.item.ItemStack, sneak: Boolean = false): Boolean {
            player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, stack)
            player.isSneaking = sneak
            val (hx, hy, hz) = hitFor(slot)
            val result = block.onBlockActivated(world, pos, world.getBlockState(pos), player, net.minecraft.util.EnumHand.MAIN_HAND, facing, hx, hy, hz)
            player.isSneaking = false
            return result
        }
        val placedGun = click(base, 0, createGunStack(gunId))
        val placedGun2 = click(right, 15, createGunStack(gunId))
        val rotated = click(right, 15, net.minecraft.item.ItemStack.EMPTY)
        val attachmentId = plannedScenario?.attachmentIds?.firstOrNull()
        val placedAttachment = attachmentId != null && click(base, 10, net.minecraft.item.ItemStack(LegacyItems.ATTACHMENT).also { LegacyItems.ATTACHMENT.setAttachmentId(it, attachmentId) })
        val rejected = !click(base, 3, net.minecraft.item.ItemStack(net.minecraft.init.Items.APPLE))
        val actual = world.getBlockState(base).getActualState(world, base)
        val connectedRight = actual.getValue(com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock.RIGHT)
        // Shift+空手右键：相连的两个一起锁上
        click(base, 0, net.minecraft.item.ItemStack.EMPTY, sneak = true)
        val lockedBoth = listOf(base, right).all { world.getBlockState(it).getValue(com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock.LOCKED) }
        // 潜行放置的那个不在同一组：不跟着锁上
        val extraStayedOpen = !world.getBlockState(extra).getValue(caseLocked)
        log("DISPLAY_CASE_SNEAK_TEST placedRight=$placedRight placedExtra=$placedExtra connectedRight=${rightActual.getValue(com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock.LEFT)} " +
            "extraLinked=$extraLinked extraStayedOpen=$extraStayedOpen")
        if (!placedRight || !placedExtra || extraLinked || !extraStayedOpen) {
            markFailure("display_case_sneak_placement")
        }
        player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, savedMain)
        val te = world.getTileEntity(base) as? com.tacz.legacy.common.block.entity.GunDisplayCaseTileEntity
        val te2 = world.getTileEntity(right) as? com.tacz.legacy.common.block.entity.GunDisplayCaseTileEntity
        log("DISPLAY_CASE_TEST facing=$facing placedGun=$placedGun placedGun2=$placedGun2 rotated=$rotated rotation=${te2?.getRotation(15)} " +
            "placedAttachment=$placedAttachment appleRejected=$rejected connectedRight=$connectedRight lockedBoth=$lockedBoth " +
            "slot0=${te?.getItem(0)?.displayName} slot10=${te?.getItem(10)?.displayName}")
        if (!(placedGun && placedGun2 && rotated && rejected && connectedRight && lockedBoth) || te?.getItem(0)?.isEmpty != false || te2?.getRotation(15) != 1) {
            markFailure("display_case_interaction")
        }

        // 洞洞板：在展示柜另一侧放一块，再在它正前方放一块垂直的，拼成转角；主面和折面各挂一件物品
        val pegboard = com.tacz.legacy.common.block.LegacyBlocks.GLOW_GUN_PEGBOARD
        val boardA = base.offset(com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock.rightOf(facing), 3)
        val boardB = boardA.offset(facing)
        val sideFacing = facing.rotateYCCW()
        world.setBlockState(boardA, pegboard.defaultState.withProperty(com.tacz.legacy.common.block.LegacyGunPegboardBlock.FACING, facing), 3)
        world.setBlockState(boardB, pegboard.defaultState.withProperty(com.tacz.legacy.common.block.LegacyGunPegboardBlock.FACING, sideFacing), 3)
        val shapeA = world.getBlockState(boardA).getActualState(world, boardA).getValue(com.tacz.legacy.common.block.LegacyGunPegboardBlock.SHAPE)
        fun faceHit(face: net.minecraft.util.EnumFacing, faceSlot: Int): Triple<Float, Float, Float> {
            val u = (faceSlot % 4 + 0.5f) / 4f
            val y = (faceSlot / 4 + 0.5f) / 4f
            val d = 3f / 16f
            return when (face) {
                net.minecraft.util.EnumFacing.SOUTH -> Triple(1f - u, y, d)
                net.minecraft.util.EnumFacing.EAST -> Triple(d, y, u)
                net.minecraft.util.EnumFacing.WEST -> Triple(1f - d, y, 1f - u)
                else -> Triple(u, y, 1f - d)
            }
        }
        fun hang(pos: net.minecraft.util.math.BlockPos, face: net.minecraft.util.EnumFacing, faceSlot: Int, stack: net.minecraft.item.ItemStack): Boolean {
            player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, stack)
            val (hx, hy, hz) = faceHit(face, faceSlot)
            val result = pegboard.onBlockActivated(world, pos, world.getBlockState(pos), player, net.minecraft.util.EnumHand.MAIN_HAND, face, hx, hy, hz)
            player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, savedMain)
            return result
        }
        val hungMain = hang(boardA, facing, 5, createGunStack(gunId))
        val hungCorner = hang(boardA, sideFacing, 6, createGunStack(gunId))
        val peg = world.getTileEntity(boardA) as? com.tacz.legacy.common.block.entity.GunPegboardTileEntity
        log("PEGBOARD_TEST shapeA=$shapeA hungMain=$hungMain hungCorner=$hungCorner main5=${peg?.getItem(5)?.displayName} corner22=${peg?.getItem(22)?.displayName} glowing=${peg?.isDisplayGlowing}")
        if (shapeA != com.tacz.legacy.common.block.PegboardShape.CORNER_LEFT || !hungMain || !hungCorner || peg?.getItem(22)?.isEmpty != false) {
            markFailure("pegboard_interaction")
        }

        // 洞洞板染色：染料合成 → 放置时继承 → 掉落物颜色 → 炼药锅洗色
        val dyeGrid = net.minecraft.inventory.InventoryCrafting(object : net.minecraft.inventory.Container() {
            override fun canInteractWith(playerIn: net.minecraft.entity.player.EntityPlayer): Boolean = true
        }, 3, 3)
        dyeGrid.setInventorySlotContents(0, net.minecraft.item.ItemStack(LegacyItems.GLOW_GUN_PEGBOARD))
        dyeGrid.setInventorySlotContents(1, net.minecraft.item.ItemStack(net.minecraft.init.Items.DYE, 1, net.minecraft.item.EnumDyeColor.RED.dyeDamage))
        val dyed = net.minecraft.item.crafting.CraftingManager.findMatchingRecipe(dyeGrid, world)?.getCraftingResult(dyeGrid) ?: net.minecraft.item.ItemStack.EMPTY
        val dyedColor = com.tacz.legacy.common.item.GunPegboardItem.getColor(dyed)
        peg?.setColor(dyedColor, false)
        val dyedState = world.getBlockState(boardA).getActualState(world, boardA).getValue(com.tacz.legacy.common.block.LegacyGunPegboardBlock.DYED)
        // 放在 A 的上面（点击 A 的顶面），不影响 A 的转角，也不占用潜行放置的展示柜的位置
        val boardC = boardA.up()
        val placeSide = net.minecraft.util.EnumFacing.UP
        val placedC = LegacyItems.GLOW_GUN_PEGBOARD.placeBlockAt(net.minecraft.item.ItemStack(LegacyItems.GLOW_GUN_PEGBOARD), player, world, boardC, placeSide, 0.5f, 0.5f, 0.5f,
            pegboard.defaultState.withProperty(com.tacz.legacy.common.block.LegacyGunPegboardBlock.FACING, facing))
        val pegC = world.getTileEntity(boardC) as? com.tacz.legacy.common.block.entity.GunPegboardTileEntity
        fun dropColor(pos: net.minecraft.util.math.BlockPos): Int {
            val list = net.minecraft.util.NonNullList.create<net.minecraft.item.ItemStack>()
            pegboard.getDrops(list, world, pos, world.getBlockState(pos), 0)
            return com.tacz.legacy.common.item.GunPegboardItem.getColor(list.first())
        }
        val dropA = dropColor(boardA)
        val dropC = dropColor(boardC)
        // 炼药锅放在展示柜右下方的脚边（储存箱在展示柜正下方）
        val cauldronPos = base.down(2).offset(com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock.rightOf(facing))
        world.setBlockState(cauldronPos, net.minecraft.init.Blocks.CAULDRON.defaultState.withProperty(net.minecraft.block.BlockCauldron.LEVEL, 3), 3)
        val washStack = dyed.copy()
        player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, washStack)
        val washEvent = net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock(player, net.minecraft.util.EnumHand.MAIN_HAND, cauldronPos,
            net.minecraft.util.EnumFacing.UP, net.minecraft.util.math.Vec3d(cauldronPos).add(0.5, 1.0, 0.5))
        com.tacz.legacy.common.event.BlockInteractionEvents.onRightClickBlock(washEvent)
        player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, savedMain)
        val washedColor = com.tacz.legacy.common.item.GunPegboardItem.getColor(washStack)
        val cauldronLevel = world.getBlockState(cauldronPos).getValue(net.minecraft.block.BlockCauldron.LEVEL)
        log("PEGBOARD_DYE_TEST dyedColor=${Integer.toHexString(dyedColor)} dyedState=$dyedState placedC=$placedC inheritedC=${pegC?.color?.let(Integer::toHexString)}/${pegC?.inheritedColor} " +
            "dropA=${Integer.toHexString(dropA)} dropC=$dropC washed=$washedColor cauldron=3->$cauldronLevel canceled=${washEvent.isCanceled}")
        if (dyedColor < 0 || !dyedState || !placedC || pegC?.color != dyedColor || pegC.inheritedColor != true || dropA != dyedColor || dropC != -1 ||
            washedColor != -1 || cauldronLevel != 2
        ) {
            markFailure("pegboard_dye")
        }

        // 弹药储存箱：存入、补充/倒空弹药盒、界面取放、带内容掉落、升级配方、比较器
        val storageBlock = com.tacz.legacy.common.block.LegacyBlocks.AMMO_STORAGE
        val storagePos = base.down(2)
        world.setBlockState(storagePos, storageBlock.defaultState.withProperty(com.tacz.legacy.common.block.LegacyAmmoStorageBlock.FACING, facing), 3)
        val storage = world.getTileEntity(storagePos) as? com.tacz.legacy.common.block.entity.AmmoStorageTileEntity ?: return markFailure("ammo_storage_no_te")
        val ammoId = GunDataAccessor.getGunData(gunId)?.ammoId ?: return markFailure("ammo_storage_no_ammo")
        val ammoStack = net.minecraft.item.ItemStack(LegacyItems.AMMO).also { LegacyItems.AMMO.setAmmoId(it, ammoId) }
        val stackSize = ammoStack.maxStackSize
        val inserted = storage.inventory.insert(ammoStack.copy().apply { count = stackSize }, false) + storage.inventory.insert(ammoStack.copy().apply { count = stackSize }, false)
        val rejectedApple = storage.inventory.insert(net.minecraft.item.ItemStack(net.minecraft.init.Items.APPLE, 5), false) == 0
        fun storedCount(): Long = storage.contents().firstOrNull()?.count ?: 0
        val box = net.minecraft.item.ItemStack(LegacyItems.AMMO_BOX).also { LegacyItems.AMMO_BOX.setAmmoId(it, ammoId); LegacyItems.AMMO_BOX.setAmmoCount(it, 0) }
        player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, box)
        storageBlock.onBlockActivated(world, storagePos, world.getBlockState(storagePos), player, net.minecraft.util.EnumHand.MAIN_HAND, facing, 0.5f, 0.5f, 0.5f)
        val boxAfterFill = LegacyItems.AMMO_BOX.getAmmoCount(box)
        val storedAfterFill = storedCount()
        player.isSneaking = true
        storageBlock.onBlockActivated(world, storagePos, world.getBlockState(storagePos), player, net.minecraft.util.EnumHand.MAIN_HAND, facing, 0.5f, 0.5f, 0.5f)
        player.isSneaking = false
        val boxAfterUnload = LegacyItems.AMMO_BOX.getAmmoCount(box)
        val storedAfterUnload = storedCount()
        player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, savedMain)
        val container = com.tacz.legacy.common.inventory.AmmoStorageContainer(player, storage)
        container.detectAndSendChanges()
        val entryId = container.entries.firstOrNull()?.id ?: -1
        container.handleInteraction(entryId, com.tacz.legacy.common.inventory.AmmoStorageContainer.ACTION_PICKUP)
        val carriedAfterPick = player.inventory.itemStack.count
        container.handleInteraction(-1, com.tacz.legacy.common.inventory.AmmoStorageContainer.ACTION_PICKUP)
        val carriedAfterPut = player.inventory.itemStack.count
        val comparator = storageBlock.getComparatorInputOverride(world.getBlockState(storagePos), world, storagePos)
        val drops = net.minecraft.util.NonNullList.create<net.minecraft.item.ItemStack>()
        storageBlock.getDrops(drops, world, storagePos, world.getBlockState(storagePos), 0)
        val dropHasContents = drops.firstOrNull()?.tagCompound?.hasKey(com.tacz.legacy.common.block.LegacyAmmoStorageBlock.BLOCK_ENTITY_TAG) == true
        val craftGrid = net.minecraft.inventory.InventoryCrafting(object : net.minecraft.inventory.Container() {
            override fun canInteractWith(playerIn: net.minecraft.entity.player.EntityPlayer): Boolean = true
        }, 3, 3)
        for (i in 0 until 9) craftGrid.setInventorySlotContents(i, if (i == 4) drops.first().copy() else net.minecraft.item.ItemStack(net.minecraft.init.Items.GOLD_INGOT))
        val upgrade = net.minecraft.item.crafting.CraftingManager.findMatchingRecipe(craftGrid, world)
        val upgraded = upgrade?.getCraftingResult(craftGrid)
        val upgradeKeeps = upgraded?.item === LegacyItems.AMMO_STORAGE_GOLD && upgraded.tagCompound?.hasKey(com.tacz.legacy.common.block.LegacyAmmoStorageBlock.BLOCK_ENTITY_TAG) == true
        log("AMMO_STORAGE_TEST inserted=$inserted appleRejected=$rejectedApple boxFill=0->$boxAfterFill stored=${inserted}->$storedAfterFill " +
            "unload box=$boxAfterUnload stored=$storedAfterUnload pick=$carriedAfterPick put=$carriedAfterPut comparator=$comparator " +
            "dropHasContents=$dropHasContents upgradeKeeps=$upgradeKeeps")
        if (inserted != stackSize * 2 || !rejectedApple || boxAfterFill <= 0 || storedAfterUnload != inserted.toLong() || boxAfterUnload != 0 ||
            carriedAfterPick <= 0 || carriedAfterPut != 0 || comparator <= 0 || !dropHasContents || !upgradeKeeps
        ) {
            markFailure("ammo_storage_interaction")
        }
        // 交互键：持枪对着储存箱取出一组当前枪械的弹药；同一 tick 再按一次应被冷却挡住
        player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, savedMain)
        fun ammoInInventory(): Int = player.inventory.mainInventory.filter { (it.item as? com.tacz.legacy.api.item.IAmmo)?.getAmmoId(it) == ammoId }.sumOf { it.count }
        val ammoBeforeKey = ammoInInventory()
        val storedBeforeKey = storedCount()
        val interact = com.tacz.legacy.common.network.message.client.ClientMessageAmmoStorageInteract(storagePos)
        interact.handle(player, storagePos)
        val ammoAfterKey = ammoInInventory()
        interact.handle(player, storagePos)
        val ammoAfterCooldown = ammoInInventory()
        log("AMMO_STORAGE_KEY_TEST inventory=$ammoBeforeKey->$ammoAfterKey->$ammoAfterCooldown stored=$storedBeforeKey->${storedCount()}")
        if (ammoAfterKey - ammoBeforeKey != stackSize || ammoAfterCooldown != ammoAfterKey || storedCount() != storedBeforeKey - stackSize) {
            markFailure("ammo_storage_interact_key")
        }
        testBlockDrops(player, world, base, boardA, boardB, storagePos, savedMain, ammoStack)
        if (java.lang.Boolean.getBoolean("tacz.focusedSmoke.ammoStorageGui")) {
            player.openGui(TACZLegacy, com.tacz.legacy.common.gui.LegacyGuiIds.AMMO_STORAGE, world, storagePos.x, storagePos.y, storagePos.z)
        }
    }

    /** 转角拆开时折面上的物品掉落、展示柜拆掉时掉在正面、潜行把弹药盒倒进储存箱、漏斗抽取、投射物命中标靶、制作产物掉在脚下 */
    private fun testBlockDrops(
        player: net.minecraft.entity.player.EntityPlayerMP,
        world: net.minecraft.world.WorldServer,
        casePos: net.minecraft.util.math.BlockPos,
        cornerPos: net.minecraft.util.math.BlockPos,
        cornerFrontPos: net.minecraft.util.math.BlockPos,
        storagePos: net.minecraft.util.math.BlockPos,
        savedMain: net.minecraft.item.ItemStack,
        ammoStack: net.minecraft.item.ItemStack,
    ) {
        val mainHand = net.minecraft.util.EnumHand.MAIN_HAND
        fun itemsIn(pos: net.minecraft.util.math.BlockPos) =
            world.getEntitiesWithinAABB(net.minecraft.entity.item.EntityItem::class.java, net.minecraft.util.math.AxisAlignedBB(pos)).map { it.item }
        val corner = world.getTileEntity(cornerPos) as com.tacz.legacy.common.block.entity.GunPegboardTileEntity
        val cornerFacing = corner.slotFacing(22)
        world.setBlockToAir(cornerFrontPos)
        val cornerDropped = itemsIn(cornerPos.offset(cornerFacing)).count { it.item is IGun }
        val mainKept = !corner.getItem(5).isEmpty && corner.getItem(22).isEmpty
        val caseFacing = world.getBlockState(casePos).getValue(com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock.FACING)
        world.setBlockToAir(casePos)
        val caseDropped = itemsIn(casePos.offset(caseFacing)).size

        val storage = world.getTileEntity(storagePos) as com.tacz.legacy.common.block.entity.AmmoStorageTileEntity
        fun stored(): Long = storage.contents().sumOf { it.count }
        val storedBefore = stored()
        val ammoId = LegacyItems.AMMO.getAmmoId(ammoStack)
        val box = ItemStack(LegacyItems.AMMO_BOX).also { LegacyItems.AMMO_BOX.setAmmoId(it, ammoId); LegacyItems.AMMO_BOX.setAmmoCount(it, 7) }
        player.setHeldItem(mainHand, box)
        player.isSneaking = true
        player.interactionManager.processRightClickBlock(player, world, box, mainHand, storagePos, net.minecraft.util.EnumFacing.UP, 0.5f, 1.0f, 0.5f)
        player.isSneaking = false
        player.setHeldItem(mainHand, savedMain)
        val unloaded = stored() - storedBefore
        val hopperPos = storagePos.down()
        world.setBlockState(hopperPos, net.minecraft.init.Blocks.HOPPER.defaultState)
        val hopper = world.getTileEntity(hopperPos) as net.minecraft.tileentity.TileEntityHopper
        net.minecraft.tileentity.TileEntityHopper.pullItems(hopper)
        val pulled = (0 until hopper.sizeInventory).sumOf { hopper.getStackInSlot(it).count }

        // 雪球和箭从正面命中标靶的上半格：标靶倒下；从背面命中没有反应
        val target = com.tacz.legacy.common.block.LegacyBlocks.TARGET
        val targetPos = player.position.up(20)
        fun targetFalls(projectile: net.minecraft.entity.Entity, fromFront: Boolean): Boolean {
            target.onBlockPlacedBy(world, targetPos, target.defaultState.withProperty(com.tacz.legacy.common.block.LegacyTallBlock.FACING, net.minecraft.util.EnumFacing.NORTH)
                .also { world.setBlockState(targetPos, it) }, player, ItemStack.EMPTY)
            val side = if (fromFront) 1.0 else -1.0
            projectile.setPosition(targetPos.x + 0.5, targetPos.y + 1.3, targetPos.z + 0.5 + side)
            projectile.motionZ = -2.0 * side
            projectile.onUpdate()
            val fallen = !world.getBlockState(targetPos).getValue(com.tacz.legacy.common.block.LegacyTargetBlock.STAND)
            world.setBlockToAir(targetPos)
            return fallen
        }
        val snowballHit = targetFalls(net.minecraft.entity.projectile.EntitySnowball(world), fromFront = true)
        val arrowHit = targetFalls(net.minecraft.entity.projectile.EntityTippedArrow(world), fromFront = true)
        val backIgnored = !targetFalls(net.minecraft.entity.projectile.EntitySnowball(world), fromFront = false)

        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val recipe = com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime.recipes(snapshot).values
            .first { it.result.item is com.tacz.legacy.api.item.IAmmo && it.result.count > it.result.maxStackSize }
        val feet = net.minecraft.util.math.AxisAlignedBB(player.position).grow(1.0)
        fun crafted() = world.getEntitiesWithinAABB(net.minecraft.entity.item.EntityItem::class.java, feet)
            .map { it.item }.filter { ItemStack.areItemStackTagsEqual(it, recipe.result) }
        val craftedBefore = crafted().sumOf { it.count }
        val table = snapshot.blocks.keys.first { com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime.isVisibleForWorkbench(recipe, it, snapshot = snapshot) }
        com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime.craft(player, table, recipe.id)
        val craftedStacks = crafted().map { it.count }
        log("BLOCK_DROPS_TEST cornerDropped=$cornerDropped mainKept=$mainKept caseDropped=$caseDropped unloaded=$unloaded pulled=$pulled " +
            "snowballHit=$snowballHit arrowHit=$arrowHit backIgnored=$backIgnored " +
            "crafted=$craftedStacks of ${recipe.result.count} limit=${recipe.result.maxStackSize}")
        if (cornerDropped != 1 || !mainKept || caseDropped != 2 || unloaded != 7L || pulled != 1 ||
            !snowballHit || !arrowHit || !backIgnored ||
            craftedStacks.sum() - craftedBefore != recipe.result.count || craftedStacks.any { it > recipe.result.maxStackSize }
        ) {
            markFailure("block_drops")
        }
    }

    // ---- 脚本配方测试：CraftTweaker / GroovyScript 测试脚本（scripts/focused_smoke/）的修改应体现在工作台配方里 ----

    private var scriptRecipeChecked: Boolean = false

    @SubscribeEvent
    fun onServerTickScriptRecipes(event: net.minecraftforge.fml.common.gameevent.TickEvent.ServerTickEvent) {
        if (!enabled || scriptRecipeChecked || !serverGearReady || !java.lang.Boolean.getBoolean("tacz.focusedSmoke.scriptRecipeTest") ||
            event.phase != net.minecraftforge.fml.common.gameevent.TickEvent.Phase.END
        ) {
            return
        }
        scriptRecipeChecked = true
        val runtime = com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
        val recipes = runtime.recipes()
        val cheap = recipes[ResourceLocation("tacz_test", "gun/cheap_m4a1")]
        val bulk = recipes[ResourceLocation("tacz_test", "ammo/bulk_9mm")]
        val aa12Removed = ResourceLocation("tacz", "gun/aa12") !in recipes
        val ak47Removed = recipes.values.none { (it.result.item as? IGun)?.getGunId(it.result) == ResourceLocation("tacz", "ak47") }
        // 按结果移除只应影响 AK47，其余枪包配方（例如 M4A1）必须保留
        val m4PackKept = ResourceLocation("tacz", "gun/m4a1") in recipes
        val gunTable = com.tacz.legacy.api.DefaultAssets.DEFAULT_BLOCK_ID
        val cheapVisible = runtime.visibleRecipes(gunTable, null, emptySet(), "", ItemStack.EMPTY, false).any { it.id == cheap?.id }
        val bulkInGunTable = runtime.visibleRecipes(gunTable, null, emptySet(), "", ItemStack.EMPTY, false).any { it.id == bulk?.id }
        val bulkInAmmoTable = runtime.visibleRecipes(ResourceLocation("tacz", "ammo_workbench"), null, emptySet(), "", ItemStack.EMPTY, false).any { it.id == bulk?.id }
        log("SCRIPT_RECIPE_TEST cheap=${cheap?.group}/${cheap?.materials?.map { it.count }} cheapVisible=$cheapVisible bulk=${bulk?.result?.count}@${bulk?.group} " +
            "bulkInGunTable=$bulkInGunTable bulkInAmmoTable=$bulkInAmmoTable aa12Removed=$aa12Removed ak47Removed=$ak47Removed m4PackKept=$m4PackKept total=${recipes.size}")
        if (cheap == null || !cheapVisible || bulk == null || bulkInGunTable || !bulkInAmmoTable || !aa12Removed || !ak47Removed || !m4PackKept) {
            markFailure("script_recipes")
        }
    }

    // ---- 其他实体开火的第三人称枪口火焰测试：面前放一只持枪僵尸，服务端定时广播它的开火消息 ----

    private var otherMuzzleZombie: net.minecraft.entity.monster.EntityZombie? = null
    private var otherMuzzleTicks: Int = 0
    private var otherMuzzleShots: Int = 0

    @SubscribeEvent
    fun onServerTickOtherMuzzle(event: net.minecraftforge.fml.common.gameevent.TickEvent.ServerTickEvent) {
        if (!enabled || !serverGearReady || !java.lang.Boolean.getBoolean("tacz.focusedSmoke.otherMuzzleTest") ||
            event.phase != net.minecraftforge.fml.common.gameevent.TickEvent.Phase.END || otherMuzzleShots >= 10
        ) {
            return
        }
        val server = net.minecraftforge.fml.common.FMLCommonHandler.instance().minecraftServerInstance ?: return
        val player = focusedPlayerId?.let(server.playerList::getPlayerByUUID) ?: return
        val gunId = plannedScenario?.regularGunId ?: return
        otherMuzzleTicks++
        val zombie = otherMuzzleZombie ?: run {
            val look = player.lookVec
            val horizontal = net.minecraft.util.math.Vec3d(look.x, 0.0, look.z).normalize()
            val spawned = net.minecraft.entity.monster.EntityZombie(player.serverWorld).apply {
                setNoAI(true)
                setEntityInvulnerable(true)
                // 侧身对着玩家，枪口朝向玩家右侧，便于截图看清火焰
                setLocationAndAngles(player.posX + horizontal.x * 3.0, player.posY, player.posZ + horizontal.z * 3.0, player.rotationYaw + 90.0f, 0.0f)
                rotationYawHead = rotationYaw
                renderYawOffset = rotationYaw
                setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, createGunStack(gunId))
            }
            player.serverWorld.spawnEntity(spawned)
            otherMuzzleZombie = spawned
            otherMuzzleTicks = 0
            log("OTHER_MUZZLE_ZOMBIE_SPAWNED id=${spawned.entityId} gun=$gunId")
            spawned
        }
        if (otherMuzzleTicks >= 40 && otherMuzzleTicks % 80 == 0) {
            otherMuzzleShots++
            com.tacz.legacy.common.network.TACZNetworkHandler.sendToTrackingEntity(
                com.tacz.legacy.common.network.message.event.ServerMessageGunFire(zombie.entityId, zombie.heldItemMainhand),
                zombie,
            )
        }
    }

    // ---- SRP Beckon Stage 4 测试：从头顶正上方垂直向下射击，记录命中的实体与扣血量 ----

    private val srpBeckonTestEnabled: Boolean
        get() = java.lang.Boolean.getBoolean("tacz.focusedSmoke.srpBeckon")

    @Volatile
    private var srpBeckonCompleted: Boolean = false
    private var srpStep: Int = 0
    private var srpTicks: Int = 0
    private var srpBeckon: net.minecraft.entity.EntityLivingBase? = null
    private var srpHealthBefore: Float = 0.0f
    private var srpShot: Int = 0

    @SubscribeEvent
    fun onServerTickSrpBeckon(event: net.minecraftforge.fml.common.gameevent.TickEvent.ServerTickEvent) {
        if (!enabled || !srpBeckonTestEnabled || srpBeckonCompleted || !serverGearReady ||
            event.phase != net.minecraftforge.fml.common.gameevent.TickEvent.Phase.END
        ) {
            return
        }
        val server = net.minecraftforge.fml.common.FMLCommonHandler.instance().minecraftServerInstance ?: return
        val player = focusedPlayerId?.let(server.playerList::getPlayerByUUID) ?: return
        val world = player.serverWorld
        srpTicks++
        when (srpStep) {
            0 -> {
                world.worldInfo.difficulty = net.minecraft.world.EnumDifficulty.NORMAL
                val entity = net.minecraft.entity.EntityList.createEntityByIDFromName(
                    ResourceLocation("srparasites", "beckon_siv"), world,
                ) as? net.minecraft.entity.EntityLiving ?: return markFailure("srp_beckon_not_registered")
                val look = player.lookVec
                val horizontal = net.minecraft.util.math.Vec3d(look.x, 0.0, look.z).normalize()
                val x = player.posX + horizontal.x * 8.0
                val z = player.posZ + horizontal.z * 8.0
                entity.setLocationAndAngles(x, world.getHeight(net.minecraft.util.math.BlockPos(x, 0.0, z)).y.toDouble(), z, 0.0f, 0.0f)
                entity.setNoAI(true)
                world.spawnEntity(entity)
                srpBeckon = entity
                log("SRP_BECKON_SPAWNED class=${entity.javaClass.simpleName} size=${entity.width}x${entity.height} health=${entity.health}/${entity.maxHealth}")
                srpStep = 1
                srpTicks = 0
            }
            1 -> if (srpTicks >= 40) {
                val beckon = srpBeckon ?: return markFailure("srp_beckon_missing")
                val around = world.getEntitiesWithinAABBExcludingEntity(beckon, beckon.entityBoundingBox.grow(4.0))
                    .filter { it !== player }
                log("SRP_BECKON_STATE pos=%.1f,%.1f,%.1f bb=%s parts=%s".format(beckon.posX, beckon.posY, beckon.posZ, beckon.entityBoundingBox,
                    beckon.parts?.joinToString { "${it.javaClass.simpleName}@${it.entityBoundingBox}" }))
                around.forEach { log("SRP_BECKON_NEARBY class=${it.javaClass.name} collidable=${it.canBeCollidedWith()} bb=${it.entityBoundingBox}") }
                srpStep = 2
                srpTicks = 0
            }
            2 -> {
                val beckon = srpBeckon ?: return markFailure("srp_beckon_missing")
                val gunId = plannedScenario?.regularGunId ?: return markFailure("srp_no_gun")
                val gunData = GunDataAccessor.getGunData(gunId) ?: return markFailure("srp_no_gun_data")
                val bullet = com.tacz.legacy.common.entity.EntityKineticBullet(world, player, gunData.bulletData, gunId, gunId,
                    gunData.ammoId ?: return markFailure("srp_no_ammo"), false)
                System.getProperty("tacz.focusedSmoke.srpPierce")?.toIntOrNull()?.let { pierce ->
                    com.tacz.legacy.common.entity.EntityKineticBullet::class.java.getDeclaredField("pierce").apply { isAccessible = true }.setInt(bullet, pierce)
                }
                // 头顶正上方 4 格处垂直向下发射
                bullet.setPosition(beckon.posX, beckon.entityBoundingBox.maxY + 4.0, beckon.posZ)
                bullet.shoot(0.0, -1.0, 0.0, gunData.bulletData.speed, 0.0f)
                srpHealthBefore = beckon.health
                beckon.hurtResistantTime = 0
                world.spawnEntity(bullet)
                log("SRP_BULLET_FIRED gun=$gunId damage=${gunData.bulletData.damage} pierce=${gunData.bulletData.pierce} shot=${srpShot + 1}")
                srpStep = 3
                srpTicks = 0
            }
            3 -> if (srpTicks >= 3) {
                val beckon = srpBeckon ?: return markFailure("srp_beckon_missing")
                log("SRP_BULLET_RESULT shot=${srpShot + 1} healthDrop=${"%.2f".format(srpHealthBefore - beckon.health)} health=${beckon.health}/${beckon.maxHealth}")
                srpShot++
                if (srpShot < 3) {
                    srpStep = 2
                } else {
                    beckon.setDead()
                    srpBeckonCompleted = true
                    maybeLogPass()
                }
                srpTicks = 0
            }
        }
    }

    private var multipartHost: net.minecraft.entity.EntityLivingBase? = null
    private var multipartBodyParts: List<SmokeBodyPart> = emptyList()

    /** 模拟寄生虫模组的 EntityBody：普通 Entity，用 parent 字段持有本体并把受到的伤害转发给本体 */
    internal class SmokeBodyPart(world: net.minecraft.world.World) : net.minecraft.entity.Entity(world) {
        @JvmField
        var parent: net.minecraft.entity.EntityLivingBase? = null

        init {
            setSize(1.0f, 1.0f)
        }

        override fun entityInit() {}
        override fun readEntityFromNBT(compound: net.minecraft.nbt.NBTTagCompound) {}
        override fun writeEntityToNBT(compound: net.minecraft.nbt.NBTTagCompound) {}
        override fun canBeCollidedWith(): Boolean = true
        override fun attackEntityFrom(source: net.minecraft.util.DamageSource, amount: Float): Boolean =
            parent?.attackEntityFrom(source, amount) ?: false
    }

    /** 按原版末影龙面向玩家时的形状摆放部件：头-颈-身体-尾巴排成一列朝向玩家，两翼在身体两侧 */
    private fun layoutDragonParts(dragon: net.minecraft.entity.boss.EntityDragon, player: EntityPlayerMP) {
        val toPlayer = net.minecraft.util.math.Vec3d(player.posX - dragon.posX, 0.0, player.posZ - dragon.posZ).normalize()
        val side = net.minecraft.util.math.Vec3d(-toPlayer.z, 0.0, toPlayer.x)
        fun place(part: net.minecraft.entity.MultiPartEntityPart, forward: Double, lateral: Double) {
            part.setLocationAndAngles(
                dragon.posX + toPlayer.x * forward + side.x * lateral,
                dragon.posY,
                dragon.posZ + toPlayer.z * forward + side.z * lateral,
                0.0f, 0.0f,
            )
        }
        place(dragon.dragonPartHead, 5.5, 0.0)
        place(dragon.dragonPartNeck, 3.5, 0.0)
        place(dragon.dragonPartBody, 0.0, 0.0)
        place(dragon.dragonPartTail1, -3.0, 0.0)
        place(dragon.dragonPartTail2, -5.0, 0.0)
        place(dragon.dragonPartTail3, -7.0, 0.0)
        place(dragon.dragonPartWing1, 0.0, 4.0)
        place(dragon.dragonPartWing2, 0.0, -4.0)
    }

    private fun spawnSideTargets(player: EntityPlayerMP, count: Int) {
        val world = player.serverWorld
        val look = player.lookVec
        val forward = net.minecraft.util.math.Vec3d(look.x, 0.0, look.z).normalize()
        val right = net.minecraft.util.math.Vec3d(-forward.z, 0.0, forward.x)
        val ids = ArrayList<Int>()
        for (i in 0 until count) {
            // 12칸 앞, 좌우로 번갈아 2·4·6…칸
            val lateral = (i / 2 + 1) * 2.0 * (if (i % 2 == 0) 1.0 else -1.0)
            val target = EntityPigZombie(world).apply {
                setNoAI(true)
                setEntityInvulnerable(true)
                setPosition(
                    player.posX + forward.x * 12.0 + right.x * lateral,
                    player.posY,
                    player.posZ + forward.z * 12.0 + right.z * lateral,
                )
                rotationYaw = player.rotationYaw + 180.0f
                renderYawOffset = rotationYaw
            }
            world.spawnEntity(target)
            ids += target.entityId
        }
        logOnce("side-targets", "SIDE_TARGETS_READY count=$count ids=${ids.joinToString(",")}")
    }

    private fun spawnHitFeedbackTarget(player: EntityPlayerMP, regularGunId: ResourceLocation) {
        val world = player.serverWorld
        val look = player.lookVec.normalize()
        val spawnDistance = System.getProperty("tacz.focusedSmoke.hitTargetDistance")?.toDoubleOrNull() ?: 8.0
        val target = EntityPigZombie(world).apply {
            setNoAI(true)
            setPosition(
                player.posX + look.x * spawnDistance,
                player.posY,
                player.posZ + look.z * spawnDistance,
            )
            rotationYaw = player.rotationYaw + 180.0f
            renderYawOffset = rotationYaw
            val baseDamage = GunDataAccessor.getGunData(regularGunId)?.bulletData?.damage ?: 4.0f
            // Set health low so a single bullet kills the target (avoids hurtResistantTime blocking follow-up damage)
            val desiredHealth = (baseDamage * 0.5f).coerceIn(1.0f, maxHealth - 0.5f)
            health = desiredHealth
        }
        world.spawnEntity(target)
        hitTargetEntityId = target.entityId
        logOnce(
            "hit-feedback-target",
            "HIT_FEEDBACK_TARGET_READY entityId=${target.entityId} type=${target.javaClass.simpleName} gun=$regularGunId health=${"%.2f".format(target.health)} pos=${"%.2f".format(target.posX)},${"%.2f".format(target.posY)},${"%.2f".format(target.posZ)}",
        )
    }

    private fun parseFireMode(rawValue: String): FireMode =
        runCatching { FireMode.valueOf(rawValue.uppercase()) }.getOrDefault(FireMode.UNKNOWN)

    @SubscribeEvent
    fun onEntityHurtByGun(event: EntityHurtByGunEvent.Post) {
        onHitTargetDamaged(event.logicalSide, event.hurtEntity?.entityId, killed = false)
    }

    @SubscribeEvent
    fun onEntityKillByGun(event: EntityKillByGunEvent) {
        onHitTargetDamaged(event.logicalSide, event.killedEntity?.entityId, killed = true)
    }

    private fun onHitTargetDamaged(side: Side, entityId: Int?, killed: Boolean) {
        if (!enabled || side != Side.SERVER || entityId == null || entityId != hitTargetEntityId) {
            return
        }
        hitTargetDamaged = true
        logOnce("hit-target-damaged", "HIT_TARGET_DAMAGED entityId=$entityId killed=$killed")
        maybeLogPass()
    }

    @SubscribeEvent
    fun onPlayerLoggedIn(event: PlayerEvent.PlayerLoggedInEvent) {
        if (!enabled) {
            return
        }
        val player = event.player as? EntityPlayerMP ?: return
        if (!player.server.isSinglePlayer) {
            logOnce("non-singleplayer", "FAIL reason=focused_smoke_requires_integrated_server")
            return
        }
        rememberFocusedPlayer(player)
        val plan = currentPlan() ?: return
        prepareSmokeGear(player, plan)
    }

    @SubscribeEvent
    fun onGunShoot(event: GunShootEvent) {
        if (!enabled || !matchesFocusedPlayer(event.shooter.uniqueID)) {
            return
        }
        val gunId = IGun.getIGunOrNull(event.gunItemStack)?.getGunId(event.gunItemStack) ?: return
        logOnce("shoot-${event.logicalSide}-$gunId", "GUN_SHOOT side=${event.logicalSide} gun=$gunId")
    }

    @SubscribeEvent
    fun onGunFire(event: GunFireEvent) {
        if (!enabled || !matchesFocusedPlayer(event.shooter.uniqueID)) {
            return
        }
        val gunId = IGun.getIGunOrNull(event.gunItemStack)?.getGunId(event.gunItemStack) ?: return
        logOnce("fire-${event.logicalSide}-$gunId", "GUN_FIRE side=${event.logicalSide} gun=$gunId")
    }

    @SubscribeEvent
    fun onEntityJoinWorld(event: EntityJoinWorldEvent) {
        if (!enabled || event.world.isRemote) {
            return
        }
        val bullet = event.entity as? EntityKineticBullet ?: return
        if (!matchesFocusedPlayer(bullet.thrower?.uniqueID)) {
            return
        }
        val plan = plannedScenario ?: return
        val gunId = bullet.gunId
        val explosive = plannedScenario?.explosiveGunId == gunId || GunDataAccessor.getGunData(gunId)?.bulletData?.explosionData?.explode == true
        if (plan.regularGunId == gunId) {
            regularProjectileObserved = true
            regularGunFireCount++
            logOnce("regular-projectile", "REGULAR_PROJECTILE_OBSERVED gun=$gunId side=SERVER")
        }
        if (explosive) {
            explosiveProjectileObserved = true
            explosiveProjectileSeenAtMs = System.currentTimeMillis()
            logOnce("explosive-projectile", "EXPLOSIVE_PROJECTILE_OBSERVED gun=$gunId side=SERVER")
        }
        maybeLogPass()
    }

    @SubscribeEvent
    fun onExplosionStart(event: ExplosionEvent.Start) {
        if (!enabled || event.world.isRemote) {
            return
        }
        if (!explosiveProjectileObserved) {
            return
        }
        if (System.currentTimeMillis() - explosiveProjectileSeenAtMs > 15_000L) {
            return
        }
        explosionObserved = true
        logOnce("explosion-start", "EXPLOSION_OBSERVED side=SERVER x=${"%.2f".format(event.explosion.position.x)} y=${"%.2f".format(event.explosion.position.y)} z=${"%.2f".format(event.explosion.position.z)}")
        maybeLogPass()
    }
}

private fun JsonObject.safeObject(key: String): JsonObject? =
    get(key)?.takeIf(JsonElement::isJsonObject)?.asJsonObject

private fun JsonObject.safeString(key: String): String? =
    get(key)
        ?.takeIf(JsonElement::isJsonPrimitive)
        ?.asString
        ?.takeIf(String::isNotBlank)

private fun JsonObject.safeBoolean(key: String, defaultValue: Boolean = false): Boolean =
    get(key)
        ?.takeIf { !it.isJsonNull }
        ?.asBoolean
        ?: defaultValue

private fun JsonObject.safeResourceLocation(key: String): ResourceLocation? =
    safeString(key)?.let { raw ->
        runCatching { ResourceLocation(raw) }.getOrNull()
    }

private fun JsonObject.jsonArraySize(key: String): Int =
    getAsJsonArray(key)?.size() ?: 0
