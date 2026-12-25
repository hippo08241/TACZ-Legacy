package com.tacz.legacy.common.resource

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageSyncGunPack
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.FMLCommonHandler
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.PlayerEvent
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * 枪包同步条目的二进制格式：gzip( 版本号, 条目数, [类型名, 资源 ID, 原文 UTF-8 长度, 原文]... )。
 * 类型按名字写入，未知类型（服务器版本更新）在读取时跳过。
 */
internal object TACZPackSyncCodec {
    private const val FORMAT_VERSION: Int = 1
    private const val MAX_DECODED_BYTES: Long = 64L * 1024 * 1024
    private const val MAX_ENTRIES: Int = 1_000_000
    private const val MAX_ENTRY_BYTES: Int = 16 * 1024 * 1024

    fun encode(entries: List<TACZPackSyncEntry>): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(GZIPOutputStream(bytes)).use { out ->
            out.writeInt(FORMAT_VERSION)
            out.writeInt(entries.size)
            entries.forEach { entry ->
                out.writeUTF(entry.type.name)
                out.writeUTF(entry.id.toString())
                val text = entry.text.toByteArray(Charsets.UTF_8)
                out.writeInt(text.size)
                out.write(text)
            }
        }
        return bytes.toByteArray()
    }

    /** 解码失败（格式错误、版本不符、超过大小上限）时抛出 [IOException]。 */
    fun decode(payload: ByteArray): List<TACZPackSyncEntry> {
        DataInputStream(LimitedInputStream(GZIPInputStream(ByteArrayInputStream(payload)), MAX_DECODED_BYTES)).use { input ->
            val version = input.readInt()
            if (version != FORMAT_VERSION) {
                throw IOException("Unsupported gun pack sync format $version (expected $FORMAT_VERSION)")
            }
            val count = input.readInt()
            if (count < 0 || count > MAX_ENTRIES) {
                throw IOException("Invalid gun pack sync entry count $count")
            }
            val entries = ArrayList<TACZPackSyncEntry>(minOf(count, 4096))
            repeat(count) {
                val typeName = input.readUTF()
                val id = ResourceLocation(input.readUTF())
                val length = input.readInt()
                if (length < 0 || length > MAX_ENTRY_BYTES) {
                    throw IOException("Invalid gun pack sync entry length $length for $id")
                }
                val text = ByteArray(length).also(input::readFully).toString(Charsets.UTF_8)
                val type = TACZPackEntryType.values().firstOrNull { it.name == typeName && it.synced }
                if (type == null) {
                    TACZLegacy.logger.warn("[GunPackSync] Skipping unknown synced entry type {} ({})", typeName, id)
                } else {
                    entries += TACZPackSyncEntry(type, id, text)
                }
            }
            return entries
        }
    }

    /** 解压后的总字节数超过上限时中止，防止异常数据包撑爆内存。 */
    private class LimitedInputStream(input: InputStream, private val limit: Long) : FilterInputStream(input) {
        private var count: Long = 0

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) {
                advance(1)
            }
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val read = super.read(b, off, len)
            if (read > 0) {
                advance(read.toLong())
            }
            return read
        }

        private fun advance(amount: Long) {
            count += amount
            if (count > limit) {
                throw IOException("Gun pack sync payload exceeds $limit bytes after decompression")
            }
        }
    }
}

/**
 * 服务端：玩家登录时、以及 /tacz reload 之后，把枪包逻辑数据发给客户端（上游 ServerMessageSyncGunPack）。
 * 编码结果按快照缓存，同一快照只压缩一次。
 */
internal object TACZPackSyncServer {
    @Volatile
    private var cache: Pair<List<TACZPackSyncEntry>, ByteArray>? = null

    internal fun payload(): ByteArray {
        val entries = TACZGunPackRuntimeRegistry.getSnapshot().syncEntries
        cache?.let { (cachedEntries, bytes) -> if (cachedEntries === entries) return bytes }
        val bytes = TACZPackSyncCodec.encode(entries)
        cache = entries to bytes
        return bytes
    }

    @SubscribeEvent
    fun onPlayerLoggedIn(event: PlayerEvent.PlayerLoggedInEvent) {
        val player = event.player as? EntityPlayerMP ?: return
        // 单人游戏 / 局域网主机的客户端与内置服务器共用同一份快照，不需要同步
        val server = player.server ?: return
        if (!server.isDedicatedServer && player.name == server.serverOwner) {
            return
        }
        TACZNetworkHandler.sendToPlayer(ServerMessageSyncGunPack(payload()), player)
    }

    /** 枪包重载后发给所有在线玩家（在服务器线程执行）。 */
    internal fun broadcast() {
        val server = FMLCommonHandler.instance().minecraftServerInstance ?: return
        server.addScheduledTask {
            if (server.playerList.currentPlayerCount > 0) {
                TACZNetworkHandler.CHANNEL.sendToAll(ServerMessageSyncGunPack(payload()))
            }
        }
    }
}
