package com.tacz.legacy.harness.client

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.client.audio.TACZAudioRuntime
import com.tacz.legacy.client.audio.TACZAudioSubmissionDisposition
import com.tacz.legacy.client.gameplay.LegacyClientPlayerGunBridge
import com.tacz.legacy.harness.FocusedSmokeRuntime
import net.minecraft.client.Minecraft
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent

/** 不改动本体，只从外面看：提交了哪些枪械音效，并在需要时保持瞄准 */
internal object GameObserver {
    private const val STRICT_PREFLIGHT_PROPERTY: String = "tacz.audio.preflight.strict"
    private val loggedRequests = HashSet<String>()
    private var preflightChecked = false

    @SubscribeEvent
    fun onClientTick(event: TickEvent.ClientTickEvent) {
        val player = Minecraft.getMinecraft().player
        if (event.phase != TickEvent.Phase.END || player == null) {
            return
        }
        checkPreflight()
        TACZAudioRuntime.getRecentSubmissions().forEach { record ->
            if (loggedRequests.add("${record.origin}|${record.soundId}|${record.backendMode}|${record.disposition}")) {
                TACZLegacy.logger.info(
                    "[FocusedSmoke][Audio] request origin={} sound={} backend={} status={} result={} note={}",
                    record.origin, record.soundId, record.backendMode.name.lowercase(), record.probeStatus, record.disposition, record.notes ?: "n/a",
                )
            }
            if (record.disposition == TACZAudioSubmissionDisposition.SUBMITTED_TO_BACKEND) {
                FocusedSmokeRuntime.markAudioPlaybackObserved("location=${record.soundId}")
            }
        }
        // 开始瞄准；之后由 LegacyClientPlayerGunBridgeMixin 保持
        if (FocusedSmokeRuntime.isForcedAimActive && IGun.mainHandHoldGun(player)) {
            LegacyClientPlayerGunBridge.setAimState(IGunOperator.fromLivingEntity(player), true)
        }
    }

    /** 严格模式：枪包里有不能播放的音效时判为失败 */
    private fun checkPreflight() {
        if (preflightChecked) {
            return
        }
        preflightChecked = true
        val incompatible = TACZAudioRuntime.getManifest().entries.values.count { !it.probeStatus.dedicatedCompatible }
        if (java.lang.Boolean.getBoolean(STRICT_PREFLIGHT_PROPERTY) && incompatible > 0) {
            FocusedSmokeRuntime.markFailure("audio_preflight_incompatible count=$incompatible")
        }
    }
}
