package com.tacz.legacy.addon.tweaks.bullet

import net.minecraft.util.math.BlockPos
import net.minecraft.world.WorldServer
import java.util.WeakHashMap

/** 被子弹打裂的方块：伤害累积到 1 时破坏，20 秒没有再被打中就复原（上游 BlockBreakingManager） */
internal object BlockBreakProgress {
    private const val EXPIRE_TICKS: Long = 400L

    private class Progress(var amount: Float, var updated: Long)

    private val worlds = WeakHashMap<WorldServer, HashMap<BlockPos, Progress>>()

    /** @return 是否已经打坏 */
    fun add(world: WorldServer, pos: BlockPos, amount: Float): Boolean {
        val blocks = worlds.getOrPut(world, ::HashMap)
        val progress = blocks.getOrPut(pos.toImmutable()) { Progress(0f, 0L) }
        progress.amount += amount
        progress.updated = world.totalWorldTime
        if (progress.amount >= 1f) {
            clear(world, pos)
            return true
        }
        show(world, pos, (progress.amount * 10).toInt())
        return false
    }

    fun clear(world: WorldServer, pos: BlockPos) {
        if (worlds[world]?.remove(pos) != null) {
            show(world, pos, -1)
        }
    }

    fun tick(world: WorldServer) {
        val blocks = worlds[world]?.takeIf { it.isNotEmpty() } ?: return
        blocks.filterValues { world.totalWorldTime >= it.updated + EXPIRE_TICKS }.keys.toList().forEach { clear(world, it) }
    }

    fun forget(world: WorldServer) {
        worlds.remove(world)
    }

    /** 裂纹以“谁在破坏”区分，用不会与实体重复的负数 */
    private fun show(world: WorldServer, pos: BlockPos, stage: Int): Unit =
        world.sendBlockBreakProgress(-2 - (pos.hashCode() and 0x3FFFFFFF), pos, stage)
}
