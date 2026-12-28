package com.tacz.legacy.client.audio

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.sound.TACZClientSoundHandle
import com.tacz.legacy.common.foundation.FocusedSmokeRuntime
import net.minecraft.client.Minecraft
import net.minecraft.entity.Entity
import net.minecraft.util.ResourceLocation
import org.apache.logging.log4j.Marker
import org.apache.logging.log4j.MarkerManager
import java.io.File
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

internal object TACZAudioRuntime {
    private const val BACKEND_PROPERTY: String = "tacz.audio.backend"
    private const val PREFLIGHT_PROPERTY: String = "tacz.audio.preflight"
    private const val PREFLIGHT_STRICT_PROPERTY: String = "tacz.audio.preflight.strict"
    private const val FOCUSED_SMOKE_PROPERTY: String = "tacz.focusedSmoke"
    private const val MAX_RECENT_SUBMISSIONS: Int = 64
    private const val MAX_PREFLIGHT_LOGGED_ISSUES: Int = 24

    private val MARKER: Marker = MarkerManager.getMarker("TACZAudio")
    private val focusedSmokeRequestKeys = ConcurrentHashMap.newKeySet<String>()
    private val recentSubmissions = ArrayDeque<TACZAudioSubmissionRecord>()

    @Volatile
    private var manifest: TACZAudioManifest = TACZAudioManifest(emptyMap())

    @Volatile
    private var legacyResourceResolverForTesting: ((ResourceLocation) -> Boolean)? = null

    @Volatile
    private var soundEventResolverForTesting: ((ResourceLocation) -> Boolean)? = null

    /** 上游 SOUND_RESOURCE_EXISTS_CACHE：枪包/类路径中是否有该音效的 ogg（重载时清空）。 */
    private val resourceExistsCache = ConcurrentHashMap<ResourceLocation, Boolean>()

    /** 上游 MISSING_SOUND_WARNED：缺少音源与音效事件的警告每个 id 只打一次。 */
    private val missingSoundWarned = ConcurrentHashMap.newKeySet<ResourceLocation>()

    /** 1.12 原版声音系统的提交入口；{@code taczFile} 为 false 时按 sounds.json 中的音效事件播放。 */
    fun interface VanillaSoundSubmitter {
        fun submit(taczFile: Boolean): TACZClientSoundHandle?
    }

    @JvmStatic
    fun setLegacyResourceResolverForTesting(resolver: ((ResourceLocation) -> Boolean)?) {
        legacyResourceResolverForTesting = resolver
        resourceExistsCache.clear()
    }

    @JvmStatic
    fun setSoundEventResolverForTesting(resolver: ((ResourceLocation) -> Boolean)?) {
        soundEventResolverForTesting = resolver
    }

    @JvmStatic
    fun reload(
        packSources: List<File>,
        audioReferences: Map<ResourceLocation, Set<TACZAudioReference>>,
    ) {
        manifest = TACZAudioProbe.buildManifest(packSources, audioReferences)
        synchronized(recentSubmissions) {
            recentSubmissions.clear()
        }
        focusedSmokeRequestKeys.clear()
        resourceExistsCache.clear()
        missingSoundWarned.clear()
        logManifestSummary(manifest)
    }

    @JvmStatic
    fun clear() {
        manifest = TACZAudioManifest(emptyMap())
        synchronized(recentSubmissions) {
            recentSubmissions.clear()
        }
        focusedSmokeRequestKeys.clear()
        resourceExistsCache.clear()
        missingSoundWarned.clear()
    }

    @JvmStatic
    fun getManifest(): TACZAudioManifest = manifest

    @JvmStatic
    fun getRecentSubmissions(): List<TACZAudioSubmissionRecord> = synchronized(recentSubmissions) {
        ArrayList(recentSubmissions)
    }

    @JvmStatic
    fun shouldUseLegacyMinecraftBridge(): Boolean = resolveBackendMode() == TACZAudioBackendMode.VANILLA_MINECRAFT

    @JvmStatic
    fun play(
        entity: Entity?,
        soundId: ResourceLocation,
        volume: Float,
        pitch: Float,
        distance: Int,
        origin: TACZAudioRequestOrigin,
        legacyBackend: VanillaSoundSubmitter,
    ): TACZClientSoundHandle? {
        val backendMode = resolveBackendMode()
        val descriptor = manifest.entries[soundId]
        return when (backendMode) {
            TACZAudioBackendMode.VANILLA_MINECRAFT -> {
                val legacyGate = evaluateVanillaBackendGate(soundId, descriptor)
                val instance = if (legacyGate.allowed) {
                    legacyBackend.submit(legacyGate.taczFile)
                } else {
                    null
                }
                if (instance != null && isFocusedSmokeEnabled()) {
                    FocusedSmokeRuntime.markAudioPlaybackObserved("location=$soundId class=GunSoundInstance")
                }
                recordSubmission(
                    TACZAudioSubmissionRecord(
                        origin = origin,
                        soundId = soundId,
                        backendMode = backendMode,
                        probeStatus = descriptor?.probeStatus ?: TACZAudioProbeStatus.UNTRACKED,
                        disposition = if (instance != null) {
                            TACZAudioSubmissionDisposition.SUBMITTED_TO_BACKEND
                        } else {
                            TACZAudioSubmissionDisposition.DROPPED
                        },
                        notes = legacyGate.notes,
                    )
                )
                instance
            }

            TACZAudioBackendMode.NULL -> {
                recordSubmission(
                    TACZAudioSubmissionRecord(
                        origin = origin,
                        soundId = soundId,
                        backendMode = backendMode,
                        probeStatus = descriptor?.probeStatus ?: TACZAudioProbeStatus.UNTRACKED,
                        disposition = TACZAudioSubmissionDisposition.RECORDED_ONLY,
                        notes = "null-backend",
                    )
                )
                null
            }

            TACZAudioBackendMode.DIAGNOSTIC -> {
                recordSubmission(
                    TACZAudioSubmissionRecord(
                        origin = origin,
                        soundId = soundId,
                        backendMode = backendMode,
                        probeStatus = descriptor?.probeStatus ?: TACZAudioProbeStatus.UNTRACKED,
                        disposition = TACZAudioSubmissionDisposition.RECORDED_ONLY,
                        notes = buildString {
                            append("diagnostic-backend")
                            descriptor?.notes?.let {
                                append("; ")
                                append(it)
                            }
                        },
                    )
                )
                null
            }
        }
    }

    private fun resolveBackendMode(): TACZAudioBackendMode =
        TACZAudioBackendMode.fromProperty(System.getProperty(BACKEND_PROPERTY))

    private fun evaluateVanillaBackendGate(
        soundId: ResourceLocation,
        descriptor: TACZAudioAssetDescriptor?,
    ): VanillaBackendGate {
        val baseNotes = mutableListOf<String>()
        descriptor?.notes?.let(baseNotes::add)

        val probeStatus = descriptor?.probeStatus ?: TACZAudioProbeStatus.UNTRACKED
        return when (probeStatus) {
            TACZAudioProbeStatus.SUPPORTED_OGG_VORBIS -> VanillaBackendGate(
                allowed = true,
                taczFile = true,
                notes = (listOf("legacy-backend-submission") + baseNotes).joinToString("; "),
            )

            TACZAudioProbeStatus.MISSING,
            TACZAudioProbeStatus.UNTRACKED,
            -> {
                val fallbackAsset = resolveVanillaAssetLocation(soundId)
                when {
                    legacyResourceExists(fallbackAsset) -> VanillaBackendGate(
                        allowed = true,
                        taczFile = true,
                        notes = (listOf("legacy-backend-submission", "classpath-fallback=$fallbackAsset") + baseNotes).joinToString("; "),
                    )
                    // 上游 1.2.0：没有 tacz_sounds 音源时回退到 sounds.json 中注册的同名音效事件
                    soundEventExists(soundId) -> VanillaBackendGate(
                        allowed = true,
                        taczFile = false,
                        notes = (listOf("legacy-backend-submission", "sound-event-fallback") + baseNotes).joinToString("; "),
                    )
                    else -> {
                        warnMissingSound(soundId, fallbackAsset)
                        VanillaBackendGate(
                            allowed = false,
                            taczFile = false,
                            notes = (listOf("legacy-backend-blocked", fallbackAsset.toString()) + baseNotes).joinToString("; "),
                        )
                    }
                }
            }

            else -> VanillaBackendGate(
                allowed = false,
                taczFile = false,
                notes = (listOf("legacy-backend-blocked", "status=$probeStatus") + baseNotes).joinToString("; "),
            )
        }
    }

    private fun soundEventExists(soundId: ResourceLocation): Boolean {
        soundEventResolverForTesting?.let { resolver ->
            return resolver(soundId)
        }
        return try {
            Minecraft.getMinecraft()?.soundHandler?.getAccessor(soundId) != null
        } catch (_: NoClassDefFoundError) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun warnMissingSound(soundId: ResourceLocation, asset: ResourceLocation) {
        if (missingSoundWarned.add(soundId)) {
            TACZLegacy.logger.warn(
                MARKER,
                "[TACZ Sound] Missing tacz_sounds resource and fallback sound event, skipped. sound={}, path={}",
                soundId,
                asset,
            )
        }
    }

    private fun resolveVanillaAssetLocation(soundId: ResourceLocation): ResourceLocation =
        ResourceLocation(soundId.namespace, "sounds/${soundId.path}.ogg")

    private fun legacyResourceExists(assetLocation: ResourceLocation): Boolean {
        legacyResourceResolverForTesting?.let { resolver ->
            return resolver(assetLocation)
        }
        return resourceExistsCache.getOrPut(assetLocation) {
            try {
                // getResource는 스트림을 연다: 확인 후 바로 닫는다
                Minecraft.getMinecraft()?.resourceManager?.getResource(assetLocation)?.use { true } ?: false
            } catch (_: NoClassDefFoundError) {
                false
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun isPreflightEnabled(): Boolean =
        System.getProperty(PREFLIGHT_PROPERTY, if (isFocusedSmokeEnabled()) "true" else "false").toBoolean()

    private fun isStrictPreflightEnabled(): Boolean =
        System.getProperty(PREFLIGHT_STRICT_PROPERTY, "false").toBoolean()

    private fun isFocusedSmokeEnabled(): Boolean =
        System.getProperty(FOCUSED_SMOKE_PROPERTY, "false").toBoolean()

    private fun logManifestSummary(snapshot: TACZAudioManifest) {
        val backendMode = resolveBackendMode()
        TACZLegacy.logger.info(
            MARKER,
            "Audio manifest ready: {} sounds (supported={}, incompatible={}, missing={}), backend={}",
            snapshot.totalCount,
            snapshot.supportedCount,
            snapshot.incompatibleCount,
            snapshot.missingCount,
            backendMode.name.lowercase(),
        )

        val shouldLogPreflight = isPreflightEnabled() || isFocusedSmokeEnabled()
        if (!shouldLogPreflight) {
            return
        }

        val incompatibleEntries = snapshot.entries.values.filter { !it.probeStatus.dedicatedCompatible }
        if (isFocusedSmokeEnabled()) {
            TACZLegacy.logger.info(
                "[FocusedSmoke][Audio] backend={} manifest={} supported={} incompatible={} missing={}",
                backendMode.name.lowercase(),
                snapshot.totalCount,
                snapshot.supportedCount,
                snapshot.incompatibleCount,
                snapshot.missingCount,
            )
        }

        for (descriptor in incompatibleEntries.take(MAX_PREFLIGHT_LOGGED_ISSUES)) {
            val referenceSummary = descriptor.references.joinToString(limit = 3, truncated = "…") { reference ->
                buildString {
                    append(reference.sourceType)
                    reference.ownerId?.let {
                        append('@')
                        append(it)
                    }
                    reference.key?.let {
                        append('#')
                        append(it)
                    }
                }
            }
            TACZLegacy.logger.warn(
                MARKER,
                "Audio preflight incompatible: sound={} asset={} status={} refs={} note={}",
                descriptor.soundId,
                descriptor.assetLocation ?: "<missing>",
                descriptor.probeStatus,
                referenceSummary.ifBlank { "<none>" },
                descriptor.notes ?: "n/a",
            )
            if (isFocusedSmokeEnabled()) {
                TACZLegacy.logger.info(
                    "[FocusedSmoke][Audio] incompatible sound={} asset={} status={} refs={} note={}",
                    descriptor.soundId,
                    descriptor.assetLocation ?: "<missing>",
                    descriptor.probeStatus,
                    referenceSummary.ifBlank { "<none>" },
                    descriptor.notes ?: "n/a",
                )
            }
        }

        if (incompatibleEntries.size > MAX_PREFLIGHT_LOGGED_ISSUES) {
            TACZLegacy.logger.warn(
                MARKER,
                "Audio preflight omitted {} additional incompatible sounds",
                incompatibleEntries.size - MAX_PREFLIGHT_LOGGED_ISSUES,
            )
        }

        if (isFocusedSmokeEnabled() && isStrictPreflightEnabled() && incompatibleEntries.isNotEmpty()) {
            TACZLegacy.logger.info(
                "[FocusedSmoke] FAIL reason=audio_preflight_incompatible count={}",
                incompatibleEntries.size,
            )
        }
    }

    private fun recordSubmission(record: TACZAudioSubmissionRecord) {
        synchronized(recentSubmissions) {
            if (recentSubmissions.size >= MAX_RECENT_SUBMISSIONS) {
                recentSubmissions.removeFirst()
            }
            recentSubmissions.addLast(record)
        }

        if (!isFocusedSmokeEnabled()) {
            return
        }

        val key = "${record.origin}|${record.soundId}|${record.backendMode}|${record.disposition}"
        if (focusedSmokeRequestKeys.add(key)) {
            TACZLegacy.logger.info(
                "[FocusedSmoke][Audio] request origin={} sound={} backend={} status={} result={} note={}",
                record.origin,
                record.soundId,
                record.backendMode.name.lowercase(),
                record.probeStatus,
                record.disposition,
                record.notes ?: "n/a",
            )
        }
    }

    private data class VanillaBackendGate(
        val allowed: Boolean,
        val taczFile: Boolean,
        val notes: String,
    )
}