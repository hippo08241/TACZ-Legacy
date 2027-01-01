package com.tacz.legacy.addon.tweaks

import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageSharedGunSound
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.util.ResourceLocation
import java.util.WeakHashMap

/**
 * 服务端：把玩家自己的枪声（换弹、拉栓、切枪……）转发给附近的人。
 * 要播放什么由客户端决定（服务端没有显示资源），所以限制距离、音量和次数，不能用来刷屏。
 */
internal object SharedGunSounds {
    private const val MAX_PER_SECOND: Int = 40
    private const val MAX_VOLUME: Float = 2f

    private class Window(var start: Int, var count: Int)

    private val windows = WeakHashMap<EntityPlayerMP, Window>()

    fun broadcast(player: EntityPlayerMP, sound: ResourceLocation, volume: Float, pitch: Float, distance: Int) {
        if (!Tweaks.isOn { sharedGunSounds } || player.isSpectator || !volume.isFinite() || !pitch.isFinite() || !accept(player)) {
            return
        }
        val range = distance.coerceIn(0, LegacyConfigManager.common.defaultGunOtherSoundDistance)
        val message = ServerMessageSharedGunSound(player.entityId, sound, volume.coerceIn(0f, MAX_VOLUME), pitch.coerceIn(0.5f, 2f), range)
        for (other in player.serverWorld.getPlayers(EntityPlayerMP::class.java) { it !== player && it!!.getDistanceSq(player) < range * range }) {
            TACZNetworkHandler.sendToPlayer(message, other)
        }
    }

    private fun accept(player: EntityPlayerMP): Boolean {
        val window = windows.getOrPut(player) { Window(player.ticksExisted, 0) }
        if (player.ticksExisted - window.start !in 0 until 20) {
            window.start = player.ticksExisted
            window.count = 0
        }
        return ++window.count <= MAX_PER_SECOND
    }
}
