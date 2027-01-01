package com.tacz.legacy.addon.npc

import net.minecraft.pathfinding.Path
import net.minecraft.pathfinding.PathNavigateGround
import net.minecraft.util.math.Vec3d
import net.minecraft.world.World

/**
 * 沿路径行走时，原版每 tick 都从路径的末端开始逐段检查能否走直线，每段要查看沿途的全部方块。
 * 附近有很多 NPC 时这是最大的开销，所以走到下一个路径点之前每 [INTERVAL] tick 才检查一次。
 */
internal class NpcNavigator(npc: EntityGunnerNpc, world: World) : PathNavigateGround(npc, world) {
    private var checkedPath: Path? = null
    private var checkedIndex: Int = 0
    private var nextCheck: Int = 0
    private var findsShortcut: Boolean = true

    override fun pathFollow() {
        val path = currentPath
        findsShortcut = path !== checkedPath || path?.currentPathIndex != checkedIndex || entity.ticksExisted >= nextCheck
        super.pathFollow()
        if (findsShortcut) {
            checkedPath = path
            checkedIndex = path?.currentPathIndex ?: 0
            nextCheck = entity.ticksExisted + INTERVAL
        }
    }

    override fun isDirectPathBetweenPoints(from: Vec3d, to: Vec3d, sizeX: Int, sizeY: Int, sizeZ: Int): Boolean =
        findsShortcut && super.isDirectPathBetweenPoints(from, to, sizeX, sizeY, sizeZ)

    private companion object {
        const val INTERVAL: Int = 5
    }
}
