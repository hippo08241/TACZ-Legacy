@file:Suppress("DEPRECATION")

package com.tacz.legacy.common.block

import com.tacz.legacy.common.block.entity.TargetTileEntity
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.registry.LegacySoundEvents
import net.minecraft.block.BlockDoor.EnumDoorHalf
import net.minecraft.block.SoundType
import net.minecraft.block.material.Material
import net.minecraft.block.properties.PropertyBool
import net.minecraft.block.state.BlockStateContainer
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.projectile.EntityArrow
import net.minecraft.item.ItemStack
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.EnumFacing
import net.minecraft.util.EnumHand
import net.minecraft.util.SoundCategory
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.MathHelper
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.math.Vec3d
import net.minecraft.world.IBlockAccess
import net.minecraft.world.World
import java.util.Random

/**
 * 人形标靶（上游 TargetBlock）：正面被击中后倒下 5 秒，按命中位置离靶心的远近输出 1~15 的红石信号。
 */
internal class LegacyTargetBlock(path: String) : LegacyTallBlock(path, Material.WOOD, SoundType.WOOD) {
    init {
        defaultState = blockState.baseState
            .withProperty(FACING, EnumFacing.NORTH)
            .withProperty(HALF, EnumDoorHalf.LOWER)
            .withProperty(STAND, true)
    }

    override fun createBlockState(): BlockStateContainer = BlockStateContainer(this, FACING, HALF, STAND)

    override fun getStateFromMeta(meta: Int): IBlockState = super.getStateFromMeta(meta).withProperty(STAND, meta and 8 == 0)

    override fun getMetaFromState(state: IBlockState): Int = super.getMetaFromState(state) or (if (state.getValue(STAND)) 0 else 8)

    override fun createTileEntity(world: World, state: IBlockState): TileEntity? = if (hasTileEntity(state)) TargetTileEntity() else null

    override fun createStack(tile: TileEntity?): ItemStack = ItemStack(this).also { stack ->
        (tile as? TargetTileEntity)?.customName?.let(stack::setStackDisplayName)
    }

    override fun getStateForPlacement(
        world: World, pos: BlockPos, facing: EnumFacing, hitX: Float, hitY: Float, hitZ: Float, meta: Int, placer: EntityLivingBase, hand: EnumHand,
    ): IBlockState = defaultState.withProperty(FACING, placer.horizontalFacing)

    override fun onBlockPlacedBy(world: World, pos: BlockPos, state: IBlockState, placer: EntityLivingBase, stack: ItemStack) {
        if (!world.isRemote && stack.hasDisplayName()) {
            (world.getTileEntity(pos) as? TargetTileEntity)?.setNamed(stack.displayName)
        }
    }

    // ---------------- 命中 ----------------

    /** 子弹或箭命中。只有打在正面、并且标靶立着时有效 */
    internal fun onProjectileHit(world: World, pos: BlockPos, state: IBlockState, hit: RayTraceResult): Boolean {
        if (world.isRemote || !state.getValue(STAND) || hit.sideHit.opposite != state.getValue(FACING)) {
            return false
        }
        val lower = lowerPos(pos, state)
        val tile = world.getTileEntity(lower) as? TargetTileEntity ?: return false
        tile.power = redstoneStrength(hit.hitVec, hit.sideHit.axis, state.getValue(HALF) == EnumDoorHalf.UPPER)
        setStanding(world, lower, standing = false)
        world.scheduleUpdate(lower, this, RESET_TICKS)
        // 原版声音的传播距离 = 16 × 音量
        val volume = (LegacyConfigManager.common.targetSoundDistance / 16.0f).coerceAtLeast(0.0f)
        world.playSound(null, lower, LegacySoundEvents.TARGET_BLOCK_HIT, SoundCategory.BLOCKS, volume, world.rand.nextFloat() * 0.1f + 0.9f)
        return true
    }

    /** 1.12 只有箭会在命中时回调方块；箭只是经过这一格时也会回调，所以要再确认弹道真的碰到标靶 */
    override fun onEntityCollision(worldIn: World, pos: BlockPos, state: IBlockState, entityIn: Entity) {
        if (worldIn.isRemote || entityIn !is EntityArrow || !state.getValue(STAND)) {
            return
        }
        val direction = Vec3d(entityIn.motionX, entityIn.motionY, entityIn.motionZ)
        if (direction.lengthSquared() < 1.0e-4) {
            return
        }
        val position = entityIn.positionVector
        val hit = collisionRayTrace(state, worldIn, pos, position.subtract(direction), position.add(direction)) ?: return
        onProjectileHit(worldIn, pos, state, hit)
    }

    override fun updateTick(worldIn: World, pos: BlockPos, state: IBlockState, rand: Random) {
        if (state.getValue(HALF) == EnumDoorHalf.LOWER && !state.getValue(STAND)) {
            (worldIn.getTileEntity(pos) as? TargetTileEntity)?.power = 0
            setStanding(worldIn, pos, standing = true)
        }
    }

    private fun setStanding(world: World, lower: BlockPos, standing: Boolean) {
        for (pos in arrayOf(lower.up(), lower)) {
            val state = world.getBlockState(pos)
            if (state.block === this) {
                world.setBlockState(pos, state.withProperty(STAND, standing), 3)
            }
        }
    }

    override fun canProvidePower(state: IBlockState): Boolean = true

    override fun getWeakPower(state: IBlockState, blockAccess: IBlockAccess, pos: BlockPos, side: EnumFacing): Int =
        (blockAccess.getTileEntity(lowerPos(pos, state)) as? TargetTileEntity)?.power ?: 0

    // ---------------- 形状 ----------------

    private fun boxes(state: IBlockState): List<AxisAlignedBB> {
        val alongX = state.getValue(FACING).axis == EnumFacing.Axis.X
        return when {
            state.getValue(HALF) == EnumDoorHalf.UPPER -> if (!state.getValue(STAND)) emptyList() else if (alongX) UPPER_X else UPPER_Z
            !state.getValue(STAND) -> LOWER_FALLEN
            else -> if (alongX) LOWER_X else LOWER_Z
        }
    }

    override fun getBoundingBox(state: IBlockState, source: IBlockAccess, pos: BlockPos): AxisAlignedBB =
        boxes(state).reduceOrNull(AxisAlignedBB::union) ?: NO_BOX

    override fun getCollisionBoundingBox(blockState: IBlockState, worldIn: IBlockAccess, pos: BlockPos): AxisAlignedBB? =
        boxes(blockState).reduceOrNull(AxisAlignedBB::union) ?: NULL_AABB

    override fun addCollisionBoxToList(
        state: IBlockState, worldIn: World, pos: BlockPos, entityBox: AxisAlignedBB, collidingBoxes: MutableList<AxisAlignedBB>, entityIn: Entity?, isActualState: Boolean,
    ) {
        boxes(state).forEach { addCollisionBoxToList(pos, entityBox, collidingBoxes, it) }
    }

    override fun collisionRayTrace(blockState: IBlockState, worldIn: World, pos: BlockPos, start: Vec3d, end: Vec3d): RayTraceResult? =
        boxes(blockState).mapNotNull { rayTrace(pos, start, end, it) }.minByOrNull { it.hitVec.squareDistanceTo(start) }

    internal companion object {
        /** 立着为 true；倒下时上半格没有碰撞箱 */
        internal val STAND: PropertyBool = PropertyBool.create("stand")
        private const val RESET_TICKS: Int = 5 * 20

        private fun box(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int) =
            AxisAlignedBB(x0 / 16.0, y0 / 16.0, z0 / 16.0, x1 / 16.0, y1 / 16.0, z1 / 16.0)

        private val LOWER_X = listOf(box(6, 0, 6, 10, 16, 10), box(6, 13, 2, 10, 16, 14))
        private val LOWER_Z = listOf(box(6, 0, 6, 10, 16, 10), box(2, 13, 6, 14, 16, 10))
        private val LOWER_FALLEN = listOf(box(6, 0, 6, 10, 4, 10))
        private val UPPER_X = listOf(box(6, 0, 2, 10, 16, 14))
        private val UPPER_Z = listOf(box(2, 0, 6, 14, 16, 10))
        private val NO_BOX = AxisAlignedBB(0.0, 0.0, 0.0, 0.0, 0.0, 0.0)

        /** 下半格恒为 1；上半格的靶心在 (0.5, 0.32, 0.5)，离开 0.25 格以上为最低分 */
        internal fun redstoneStrength(hit: Vec3d, axis: EnumFacing.Axis, upper: Boolean): Int {
            if (!upper) {
                return 1
            }
            val x = Math.abs(MathHelper.frac(hit.x) - 0.5)
            val y = Math.abs(MathHelper.frac(hit.y) - 0.32)
            val z = Math.abs(MathHelper.frac(hit.z) - 0.5)
            val distance = when (axis) {
                EnumFacing.Axis.Y -> maxOf(x, z)
                EnumFacing.Axis.Z -> maxOf(x, y)
                else -> maxOf(y, z)
            }
            val percent = ((0.25 - distance) / 0.25).coerceIn(0.0, 1.0)
            return MathHelper.ceil(15 * percent).coerceAtLeast(1)
        }
    }
}
