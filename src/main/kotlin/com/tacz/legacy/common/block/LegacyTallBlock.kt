@file:Suppress("DEPRECATION")

package com.tacz.legacy.common.block

import net.minecraft.block.BlockDoor.EnumDoorHalf
import net.minecraft.block.BlockHorizontal
import net.minecraft.block.SoundType
import net.minecraft.block.material.EnumPushReaction
import net.minecraft.block.material.Material
import net.minecraft.block.properties.PropertyDirection
import net.minecraft.block.properties.PropertyEnum
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.EnumBlockRenderType
import net.minecraft.util.EnumFacing
import net.minecraft.util.Mirror
import net.minecraft.util.NonNullList
import net.minecraft.util.Rotation
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.RayTraceResult
import net.minecraft.world.IBlockAccess
import net.minecraft.world.World

/**
 * 上下两格的方块（标靶、雕像）：下半格持有 TileEntity 并负责掉落，任一半消失时另一半也移除。
 * 元数据低 3 位为朝向和上下半，第 4 位留给子类。
 */
internal abstract class LegacyTallBlock(path: String, material: Material, soundType: SoundType) : LegacyBaseBlock(path, material, soundType) {
    protected abstract fun createStack(tile: TileEntity?): ItemStack

    abstract override fun createTileEntity(world: World, state: IBlockState): TileEntity?

    override fun hasTileEntity(state: IBlockState): Boolean = state.getValue(HALF) == EnumDoorHalf.LOWER

    override fun createNewTileEntity(worldIn: World, meta: Int): TileEntity? = createTileEntity(worldIn, getStateFromMeta(meta))

    override fun getRenderType(state: IBlockState): EnumBlockRenderType = EnumBlockRenderType.ENTITYBLOCK_ANIMATED

    override fun getPushReaction(state: IBlockState): EnumPushReaction = EnumPushReaction.DESTROY

    override fun getStateFromMeta(meta: Int): IBlockState = defaultState
        .withProperty(FACING, EnumFacing.byHorizontalIndex(meta and 3))
        .withProperty(HALF, if (meta and 4 != 0) EnumDoorHalf.UPPER else EnumDoorHalf.LOWER)

    override fun getMetaFromState(state: IBlockState): Int =
        state.getValue(FACING).horizontalIndex or (if (state.getValue(HALF) == EnumDoorHalf.UPPER) 4 else 0)

    override fun withRotation(state: IBlockState, rot: Rotation): IBlockState = state.withProperty(FACING, rot.rotate(state.getValue(FACING)))

    override fun withMirror(state: IBlockState, mirrorIn: Mirror): IBlockState = state.withRotation(mirrorIn.toRotation(state.getValue(FACING)))

    internal fun lowerPos(pos: BlockPos, state: IBlockState): BlockPos = if (state.getValue(HALF) == EnumDoorHalf.UPPER) pos.down() else pos

    override fun canPlaceBlockAt(worldIn: World, pos: BlockPos): Boolean {
        val above = pos.up()
        return above.y < worldIn.height && worldIn.worldBorder.contains(above) && super.canPlaceBlockAt(worldIn, pos) &&
            worldIn.getBlockState(above).block.isReplaceable(worldIn, above)
    }

    /** 在通知邻居之前就补上上半格，否则邻居的更新会把只有一半的方块判定为残缺 */
    override fun onBlockAdded(worldIn: World, pos: BlockPos, state: IBlockState) {
        val above = pos.up()
        if (state.getValue(HALF) == EnumDoorHalf.LOWER && above.y < worldIn.height && worldIn.getBlockState(above).block.isReplaceable(worldIn, above)) {
            worldIn.setBlockState(above, state.withProperty(HALF, EnumDoorHalf.UPPER), 3)
        }
    }

    override fun neighborChanged(state: IBlockState, worldIn: World, pos: BlockPos, blockIn: net.minecraft.block.Block, fromPos: BlockPos) {
        val lower = state.getValue(HALF) == EnumDoorHalf.LOWER
        val other = worldIn.getBlockState(if (lower) pos.up() else pos.down())
        if (other.block === this && other.getValue(HALF) != state.getValue(HALF)) {
            return
        }
        if (lower && !worldIn.isRemote) {
            dropBlockAsItem(worldIn, pos, state, 0)
        }
        worldIn.setBlockToAir(pos)
    }

    override fun getDrops(drops: NonNullList<ItemStack>, world: IBlockAccess, pos: BlockPos, state: IBlockState, fortune: Int) {
        if (state.getValue(HALF) == EnumDoorHalf.LOWER) {
            drops += createStack(world.getTileEntity(pos))
        }
    }

    override fun getPickBlock(state: IBlockState, target: RayTraceResult, world: World, pos: BlockPos, player: EntityPlayer): ItemStack =
        createStack(world.getTileEntity(lowerPos(pos, state)))

    // 推迟移除，使 getDrops 仍能读到 TileEntity（与工作台、原版花盆相同）
    override fun removedByPlayer(state: IBlockState, world: World, pos: BlockPos, player: EntityPlayer, willHarvest: Boolean): Boolean =
        willHarvest && state.getValue(HALF) == EnumDoorHalf.LOWER || super.removedByPlayer(state, world, pos, player, willHarvest)

    override fun harvestBlock(worldIn: World, player: EntityPlayer, pos: BlockPos, state: IBlockState, te: TileEntity?, stack: ItemStack) {
        super.harvestBlock(worldIn, player, pos, state, te, stack)
        if (state.getValue(HALF) == EnumDoorHalf.LOWER) {
            worldIn.setBlockToAir(pos)
        }
    }

    internal companion object {
        internal val FACING: PropertyDirection = BlockHorizontal.FACING
        internal val HALF: PropertyEnum<EnumDoorHalf> = PropertyEnum.create("half", EnumDoorHalf::class.java)
    }
}
