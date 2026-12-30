package com.tacz.legacy.harness

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.resource.BoltType
import com.tacz.legacy.common.resource.GunCombatData
import com.tacz.legacy.common.resource.TACZDisplayDefinition
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZLoadedAttachment
import com.tacz.legacy.common.resource.TACZLoadedGun
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.util.ResourceLocation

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
