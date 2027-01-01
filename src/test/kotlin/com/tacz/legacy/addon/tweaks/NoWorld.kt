package com.tacz.legacy.addon.tweaks

import net.minecraft.profiler.Profiler
import net.minecraft.world.GameType
import net.minecraft.world.World
import net.minecraft.world.WorldProviderSurface
import net.minecraft.world.WorldSettings
import net.minecraft.world.WorldType
import net.minecraft.world.chunk.IChunkProvider
import net.minecraft.world.storage.WorldInfo

/** 세계를 보지 않는 조건에 넘기는 자리 채우기 */
internal object NoWorld : World(
    null, WorldInfo(WorldSettings(0L, GameType.SURVIVAL, false, false, WorldType.FLAT), "test"), WorldProviderSurface(), Profiler(), false,
) {
    override fun createChunkProvider(): IChunkProvider = throw UnsupportedOperationException()

    override fun isChunkLoaded(x: Int, z: Int, allowEmpty: Boolean): Boolean = false
}
