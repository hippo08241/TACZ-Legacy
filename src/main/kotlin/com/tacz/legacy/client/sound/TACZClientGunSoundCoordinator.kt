package com.tacz.legacy.client.sound

import com.tacz.legacy.client.animation.statemachine.GunAnimationConstant
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.client.resource.GunDisplayInstance
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.pojo.display.SoundData
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.GunCombatData
import com.tacz.legacy.sound.SoundManager
import net.minecraft.entity.Entity
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import kotlin.math.roundToInt

internal object TACZClientGunSoundCoordinator {
    private var drySoundTrack: Boolean = true
    private var tmpSoundInstance: TACZClientSoundHandle? = null

    internal fun stopPlayGunSound() {
        tmpSoundInstance?.stop()
        tmpSoundInstance = null
    }

    internal fun stopPlayGunSound(display: GunDisplayInstance?, soundName: String) {
        val currentInstance = tmpSoundInstance ?: return
        val targetSound = display?.getSound(soundName) ?: return
        if (currentInstance.soundId == targetSound) {
            currentInstance.stop()
            tmpSoundInstance = null
        }
    }

    internal fun resetDryFireSound() {
        drySoundTrack = true
    }

    internal fun playShootSound(entity: Entity, display: GunDisplayInstance?, gunData: GunCombatData) {
        playFireSound(
            entity = entity,
            sound = display?.getSoundData(SoundManager.SHOOT_SOUND),
            volume = 0.8f,
            pitch = randomizedPitch(entity),
            distance = (LegacyConfigManager.common.defaultGunFireSoundDistance * gunData.fireSoundMultiplier)
                .roundToInt()
                .coerceAtLeast(0),
        )
    }

    internal fun playSilenceSound(entity: Entity, display: GunDisplayInstance?, gunData: GunCombatData) {
        playFireSound(
            entity = entity,
            sound = display?.getSoundData(SoundManager.SILENCE_SOUND),
            volume = 0.6f,
            pitch = randomizedPitch(entity),
            distance = (LegacyConfigManager.common.defaultGunSilenceSoundDistance * gunData.silenceSoundMultiplier)
                .roundToInt()
                .coerceAtLeast(0),
        )
    }

    internal fun playDryFireSound(entity: Entity, display: GunDisplayInstance?) {
        if (!drySoundTrack) {
            return
        }
        play(
            entity,
            display?.getSoundData(SoundManager.DRY_FIRE_SOUND),
            1.0f,
            randomizedPitch(entity),
            LegacyConfigManager.common.defaultGunOtherSoundDistance,
        )
        drySoundTrack = false
    }

    internal fun playReloadSound(entity: Entity, display: GunDisplayInstance?, noAmmo: Boolean) {
        tmpSoundInstance = play(
            entity,
            display?.getSoundData(if (noAmmo) SoundManager.RELOAD_EMPTY_SOUND else SoundManager.RELOAD_TACTICAL_SOUND),
            1.0f,
            1.0f,
            LegacyConfigManager.common.defaultGunOtherSoundDistance,
        )
    }

    internal fun playInspectSound(entity: Entity, display: GunDisplayInstance?, noAmmo: Boolean) {
        tmpSoundInstance = play(
            entity,
            display?.getSoundData(if (noAmmo) SoundManager.INSPECT_EMPTY_SOUND else SoundManager.INSPECT_SOUND),
            1.0f,
            1.0f,
            LegacyConfigManager.common.defaultGunOtherSoundDistance,
        )
    }

    internal fun playBoltSound(entity: Entity, display: GunDisplayInstance?) {
        tmpSoundInstance = play(
            entity,
            display?.getSoundData(SoundManager.BOLT_SOUND),
            1.0f,
            1.0f,
            LegacyConfigManager.common.defaultGunOtherSoundDistance,
        )
    }

    internal fun playDrawSound(entity: Entity, display: GunDisplayInstance?) {
        tmpSoundInstance = play(
            entity,
            display?.getSoundData(SoundManager.DRAW_SOUND),
            1.0f,
            1.0f,
            LegacyConfigManager.common.defaultGunOtherSoundDistance,
        )
    }

    internal fun playPutAwaySound(entity: Entity, display: GunDisplayInstance?) {
        tmpSoundInstance = play(
            entity,
            display?.getSoundData(SoundManager.PUT_AWAY_SOUND),
            1.0f,
            1.0f,
            LegacyConfigManager.common.defaultGunOtherSoundDistance,
        )
    }

    /** 近战音效（上游 playMeleeBayonet/Push/StockSound），按触发的动画输入选择 */
    internal fun playMeleeSound(entity: Entity, display: GunDisplayInstance?, meleeInput: String) {
        val key = when (meleeInput) {
            GunAnimationConstant.INPUT_BAYONET_MUZZLE -> SoundManager.MELEE_BAYONET
            GunAnimationConstant.INPUT_BAYONET_STOCK -> SoundManager.MELEE_STOCK
            else -> SoundManager.MELEE_PUSH
        }
        play(
            entity,
            display?.getSoundData(key),
            1.0f,
            randomizedPitch(entity),
            LegacyConfigManager.common.defaultGunOtherSoundDistance,
        )
    }

    /** 上游 playerRefitSound：改装界面装上/拆下配件时播放该配件显示文件中的 install / uninstall 音效。 */
    internal fun playRefitSound(attachmentItem: ItemStack, player: Entity, soundName: String) {
        val attachment = IAttachment.getIAttachmentOrNull(attachmentItem) ?: return
        val index = TACZClientAssetManager.getAttachmentIndex(attachment.getAttachmentId(attachmentItem)) ?: return
        play(
            player,
            index.sounds[soundName],
            1.0f,
            1.0f,
            LegacyConfigManager.common.defaultGunOtherSoundDistance,
        )
    }

    internal fun playFireSelectSound(entity: Entity, display: GunDisplayInstance?) {
        play(
            entity,
            display?.getSoundData(SoundManager.FIRE_SELECT),
            1.0f,
            1.0f,
            LegacyConfigManager.common.defaultGunOtherSoundDistance,
        )
    }

    internal fun playHeadHitSound(entity: Entity, display: GunDisplayInstance?) {
        play(
            entity,
            display?.getSoundData(SoundManager.HEAD_HIT_SOUND),
            1.0f,
            1.0f,
            LegacyConfigManager.common.defaultGunOtherSoundDistance,
            GunSoundPlayManager::playHitSound,
        )
    }

    internal fun playFleshHitSound(entity: Entity, display: GunDisplayInstance?) {
        play(
            entity,
            display?.getSoundData(SoundManager.FLESH_HIT_SOUND),
            1.0f,
            1.0f,
            LegacyConfigManager.common.defaultGunOtherSoundDistance,
            GunSoundPlayManager::playHitSound,
        )
    }

    internal fun playKillSound(entity: Entity, display: GunDisplayInstance?) {
        play(
            entity,
            display?.getSoundData(SoundManager.KILL_SOUND),
            1.0f,
            1.0f,
            LegacyConfigManager.common.defaultGunOtherSoundDistance,
        )
    }

    /** 上游 playShootSound/playSilenceSound：高频上限，固定在开火位置。 */
    private fun playFireSound(entity: Entity, sound: SoundData?, volume: Float, pitch: Float, distance: Int) {
        play(entity, sound, volume, pitch, distance, GunSoundPlayManager::playFireSound)
    }

    /** 上游 playClientSound(entity, SoundData, ...)：显示文件里的响度/音调设置覆盖默认值，再加随机范围。 */
    private fun play(
        entity: Entity,
        sound: SoundData?,
        volume: Float,
        pitch: Float,
        distance: Int,
        player: (Entity, ResourceLocation, Float, Float, Int) -> TACZClientSoundHandle? = GunSoundPlayManager::playClientSound,
    ): TACZClientSoundHandle? {
        if (sound == null) {
            return null
        }
        val random = entity.world.rand
        return player(entity, sound.sound, sound.resolveVolume(random, volume), sound.resolvePitch(random, pitch), distance)
    }

    private fun randomizedPitch(entity: Entity): Float = 0.9f + entity.world.rand.nextFloat() * 0.125f
}