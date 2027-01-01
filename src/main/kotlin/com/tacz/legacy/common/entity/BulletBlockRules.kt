package com.tacz.legacy.common.entity

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.block.Block
import net.minecraft.block.material.Material
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.init.Items
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumFacing
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.MathHelper
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.math.Vec3d
import net.minecraft.world.World
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.event.ForgeEventFactory
import net.minecraftforge.event.world.BlockEvent
import net.minecraftforge.fml.common.registry.ForgeRegistries
import net.minecraftforge.oredict.OreDictionary
import java.util.concurrent.ConcurrentHashMap

/**
 * 子弹可穿过 / 可击碎的方块（上游 AmmoBlockConfigRead）。
 * 1.12 没有方块标签，`#名称` 按矿物词典匹配（例如 `#blockGlass`、`#paneGlass`）。
 */
internal object BulletBlockRules {
    private class Matcher(val source: List<String>, configName: String) {
        private val blocks: Set<Block>
        private val oreNames: Set<String>
        private val cache = ConcurrentHashMap<IBlockState, Boolean>()

        init {
            val blockSet = HashSet<Block>()
            val ores = LinkedHashSet<String>()
            for (entry in source) {
                val value = entry.trim()
                if (value.startsWith("#")) {
                    val name = value.substring(1)
                    if (name.isNotEmpty()) ores += name
                    continue
                }
                val id = runCatching { ResourceLocation(value) }.getOrNull()
                val block = id?.takeIf(ForgeRegistries.BLOCKS::containsKey)?.let(ForgeRegistries.BLOCKS::getValue)
                if (block == null) {
                    TACZLegacy.logger.warn("Ignoring unknown block ID '{}' in ammo.{}", entry, configName)
                } else {
                    blockSet += block
                }
            }
            blocks = blockSet
            oreNames = ores
        }

        fun matches(state: IBlockState): Boolean {
            if (blocks.isEmpty() && oreNames.isEmpty()) return false
            if (state.block in blocks) return true
            if (oreNames.isEmpty()) return false
            return cache.computeIfAbsent(state, ::matchesOre)
        }

        private fun matchesOre(state: IBlockState): Boolean {
            val block = state.block
            val item = Item.getItemFromBlock(block)
            if (item === Items.AIR) return false
            val stack = ItemStack(item, 1, block.damageDropped(state))
            if (stack.isEmpty) return false
            return OreDictionary.getOreIDs(stack).any { OreDictionary.getOreName(it) in oreNames }
        }
    }

    @Volatile
    private var passThrough: Matcher = Matcher(emptyList(), "PassThroughBlocks")

    @Volatile
    private var destroy: Matcher = Matcher(emptyList(), "DestroyBlocks")

    /** 配置的列表变了（重载 / 同步）就重新解析 */
    private fun passThroughMatcher(): Matcher {
        val list = LegacyConfigManager.common.passThroughBlocks
        val current = passThrough
        if (current.source == list) return current
        return Matcher(list, "PassThroughBlocks").also { passThrough = it }
    }

    private fun destroyMatcher(): Matcher {
        val list = LegacyConfigManager.common.destroyBlocks
        val current = destroy
        if (current.source == list) return current
        return Matcher(list, "DestroyBlocks").also { destroy = it }
    }

    internal fun canPassThrough(state: IBlockState): Boolean = passThroughMatcher().matches(state)

    internal fun canDestroy(state: IBlockState): Boolean = destroyMatcher().matches(state)

    /**
     * 领地保护等是否允许 [shooter] 破坏方块：玩家射手会触发 BreakEvent（并检查出生点保护、冒险模式），非玩家射手遵循 mobGriefing。
     * 上游没有这些检查。
     */
    internal fun mayBreak(world: World, pos: BlockPos, state: IBlockState, shooter: EntityLivingBase?): Boolean {
        if (shooter !is EntityPlayerMP) {
            return ForgeEventFactory.getMobGriefingEvent(world, shooter)
        }
        return world.isBlockModifiable(shooter, pos) && shooter.capabilities.allowEdit &&
            !MinecraftForge.EVENT_BUS.post(BlockEvent.BreakEvent(world, pos, state, shooter))
    }
}

/**
 * 子弹与爆炸视线用的方块射线检测（上游 BlockRayTrace）：与原版 rayTraceBlocks(stopOnLiquid=false,
 * ignoreBlockWithoutBoundingBox=true) 相同，但跳过 PassThroughBlocks 里的方块。
 */
internal object BulletBlockRayTrace {
    internal fun isBlocked(world: World, start: Vec3d, end: Vec3d): Boolean = rayTraceBlocks(world, start, end) != null

    /**
     * @param stopsAt 按顺序询问碰到的每个方块是否停在这里（附加内容的规则可以让子弹穿过）；null 表示停在第一个
     * @return 停下的方块，未命中返回 null
     */
    internal fun rayTraceBlocks(
        world: World,
        start: Vec3d,
        end: Vec3d,
        stopsAt: ((RayTraceResult, IBlockState) -> Boolean)? = null,
    ): RayTraceResult? {
        if (start.x.isNaN() || start.y.isNaN() || start.z.isNaN() || end.x.isNaN() || end.y.isNaN() || end.z.isNaN()) {
            return null
        }
        val endX = MathHelper.floor(end.x)
        val endY = MathHelper.floor(end.y)
        val endZ = MathHelper.floor(end.z)
        var x = MathHelper.floor(start.x)
        var y = MathHelper.floor(start.y)
        var z = MathHelper.floor(start.z)
        var current = start
        hit(world, BlockPos(x, y, z), current, end, first = true, stopsAt)?.let { return it }
        var steps = 200
        while (steps-- >= 0) {
            if (current.x.isNaN() || current.y.isNaN() || current.z.isNaN()) return null
            if (x == endX && y == endY && z == endZ) return null
            var stepX = true
            var stepY = true
            var stepZ = true
            var boundX = 999.0
            var boundY = 999.0
            var boundZ = 999.0
            if (endX > x) boundX = x + 1.0 else if (endX < x) boundX = x + 0.0 else stepX = false
            if (endY > y) boundY = y + 1.0 else if (endY < y) boundY = y + 0.0 else stepY = false
            if (endZ > z) boundZ = z + 1.0 else if (endZ < z) boundZ = z + 0.0 else stepZ = false
            var tX = 999.0
            var tY = 999.0
            var tZ = 999.0
            val dX = end.x - current.x
            val dY = end.y - current.y
            val dZ = end.z - current.z
            if (stepX) tX = (boundX - current.x) / dX
            if (stepY) tY = (boundY - current.y) / dY
            if (stepZ) tZ = (boundZ - current.z) / dZ
            if (tX == -0.0) tX = -1.0E-4
            if (tY == -0.0) tY = -1.0E-4
            if (tZ == -0.0) tZ = -1.0E-4
            val facing: EnumFacing
            if (tX < tY && tX < tZ) {
                facing = if (endX > x) EnumFacing.WEST else EnumFacing.EAST
                current = Vec3d(boundX, current.y + dY * tX, current.z + dZ * tX)
            } else if (tY < tZ) {
                facing = if (endY > y) EnumFacing.DOWN else EnumFacing.UP
                current = Vec3d(current.x + dX * tY, boundY, current.z + dZ * tY)
            } else {
                facing = if (endZ > z) EnumFacing.NORTH else EnumFacing.SOUTH
                current = Vec3d(current.x + dX * tZ, current.y + dY * tZ, boundZ)
            }
            x = MathHelper.floor(current.x) - if (facing == EnumFacing.EAST) 1 else 0
            y = MathHelper.floor(current.y) - if (facing == EnumFacing.UP) 1 else 0
            z = MathHelper.floor(current.z) - if (facing == EnumFacing.SOUTH) 1 else 0
            hit(world, BlockPos(x, y, z), current, end, first = false, stopsAt)?.let { return it }
        }
        return null
    }

    private fun hit(
        world: World,
        pos: BlockPos,
        from: Vec3d,
        to: Vec3d,
        first: Boolean,
        stopsAt: ((RayTraceResult, IBlockState) -> Boolean)?,
    ): RayTraceResult? {
        val state = world.getBlockState(pos)
        if (BulletBlockRules.canPassThrough(state)) {
            return null
        }
        val hasCollision = state.getCollisionBoundingBox(world, pos) != Block.NULL_AABB
        if (!hasCollision && (first || state.material != Material.PORTAL)) {
            return null
        }
        if (!state.block.canCollideCheck(state, false)) {
            return null
        }
        val result = state.collisionRayTrace(world, pos, from, to) ?: return null
        return if (stopsAt == null || stopsAt(result, state)) result else null
    }
}
