package com.tacz.legacy.testsupport

import com.mojang.authlib.GameProfile
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.profiler.Profiler
import net.minecraft.world.GameType
import net.minecraft.world.World
import net.minecraft.world.WorldProviderSurface
import net.minecraft.world.WorldSettings
import net.minecraft.world.WorldType
import net.minecraft.world.chunk.Chunk
import net.minecraft.world.chunk.IChunkProvider
import net.minecraft.world.storage.SaveHandlerMP
import net.minecraft.world.storage.WorldInfo
import java.util.UUID

/** 单元测试用的空世界：没有区块，只用来构造实体。 */
internal open class TestWorld(remote: Boolean = false) : World(
    SaveHandlerMP(),
    WorldInfo(WorldSettings(0L, GameType.SURVIVAL, false, false, WorldType.DEFAULT), "tacz_test"),
    WorldProviderSurface(),
    Profiler(),
    remote,
) {
    init {
        provider.setWorld(this)
        chunkProvider = createChunkProvider()
    }

    override fun createChunkProvider(): IChunkProvider = object : IChunkProvider {
        override fun getLoadedChunk(x: Int, z: Int): Chunk? = null
        override fun provideChunk(x: Int, z: Int): Chunk = net.minecraft.world.chunk.EmptyChunk(this@TestWorld, x, z)
        override fun tick(): Boolean = false
        override fun makeString(): String = "tacz_test"
        override fun isChunkGeneratedAt(x: Int, z: Int): Boolean = false
    }

    override fun isChunkLoaded(x: Int, z: Int, allowEmpty: Boolean): Boolean = false
}

/** 单元测试用的玩家，可切换创造模式。 */
internal class TestPlayer(world: World, var creative: Boolean = false) :
    EntityPlayer(world, GameProfile(UUID.nameUUIDFromBytes("tacz_test".toByteArray()), "tacz_test")) {
    override fun isSpectator(): Boolean = false
    override fun isCreative(): Boolean = creative
}
