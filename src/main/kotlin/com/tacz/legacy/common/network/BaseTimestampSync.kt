package com.tacz.legacy.common.network

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.common.network.message.event.ServerMessageSyncBaseTimestamp
import java.util.WeakHashMap
import net.minecraft.entity.player.EntityPlayerMP

/**
 * 服务端：发起射击计时起点的同步，并检查往返时间。
 *
 * 客户端在收到消息时、服务端在收到回复时各自记下起点，两边相差回复在路上的时间。玩家进入游戏时服务端很忙
 * （Forge + Spigot 服务端还会把模组消息压住几秒），回复来得太晚时两边的起点对不上，之后的射击会被当成时间不符而拒绝。
 * 所以每次同步带编号，只认最新一次的回复；往返太久就重新同步，超过次数后（延迟确实很高的玩家）接受最后的结果。
 */
internal object BaseTimestampSync {
    /** 与射击时间戳检查允许的误差相同 */
    private const val MAX_ROUND_TRIP_MS: Long = 300L
    private const val MAX_RETRIES: Int = 5

    /** 超过这个时间没有回复就当作丢失 */
    private const val REPLY_TIMEOUT_MS: Long = 2000L

    private class Pending(val id: Int, val sentAt: Long, val retries: Int)

    private val pending = WeakHashMap<EntityPlayerMP, Pending>()
    private var nextId: Int = 0

    /** 玩家进入世界时调用 */
    internal fun start(player: EntityPlayerMP): Unit = send(player, 0)

    /** 射击的时间戳不符时调用。按住扳机时每一发都会失败，同步还没回来就不再发，否则编号一直更新，永远等不到最新的回复 */
    internal fun onShotRejected(player: EntityPlayerMP) {
        if (!isWaiting(pending[player]?.sentAt, GunTime.nowMillis())) {
            start(player)
        }
    }

    private fun send(player: EntityPlayerMP, retries: Int) {
        val id = nextId++
        pending[player] = Pending(id, GunTime.nowMillis(), retries)
        TACZNetworkHandler.sendToPlayer(ServerMessageSyncBaseTimestamp(id), player)
    }

    /** 在服务端主线程调用；[receivedAt] 是网络线程收到回复的时间 */
    internal fun onReply(player: EntityPlayerMP, id: Int, receivedAt: Long) {
        val request = pending[player]?.takeIf { it.id == id } ?: return
        pending.remove(player)
        IGunOperator.fromLivingEntity(player).getDataHolder().rebaseTimestamp(receivedAt)
        val roundTrip = receivedAt - request.sentAt
        TACZLegacy.logger.debug("Sync server baseTimestamp: {} (round trip {} ms)", receivedAt, roundTrip)
        if (shouldRetry(roundTrip, request.retries)) {
            send(player, request.retries + 1)
        }
    }

    internal fun isWaiting(sentAt: Long?, now: Long): Boolean = sentAt != null && now - sentAt < REPLY_TIMEOUT_MS

    internal fun shouldRetry(roundTripMs: Long, retries: Int): Boolean = roundTripMs > MAX_ROUND_TRIP_MS && retries < MAX_RETRIES
}
