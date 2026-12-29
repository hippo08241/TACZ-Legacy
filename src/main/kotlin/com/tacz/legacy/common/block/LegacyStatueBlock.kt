@file:Suppress("DEPRECATION")

package com.tacz.legacy.common.block

import com.tacz.legacy.common.advancement.TACZCriteria
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.block.entity.StatueTileEntity
import net.minecraft.block.BlockDoor.EnumDoorHalf
import net.minecraft.block.SoundType
import net.minecraft.block.material.Material
import net.minecraft.block.state.BlockStateContainer
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.EnumFacing
import net.minecraft.util.EnumHand
import net.minecraft.util.math.BlockPos
import net.minecraft.world.World

/** 雕像（上游 StatueBlock）：手持枪右键放上去，空手右键取下，枪在雕像前方悬浮展示 */
internal class LegacyStatueBlock(path: String) : LegacyTallBlock(path, Material.ROCK, SoundType.STONE) {
    init {
        defaultState = blockState.baseState.withProperty(FACING, EnumFacing.NORTH).withProperty(HALF, EnumDoorHalf.LOWER)
    }

    override fun createBlockState(): BlockStateContainer = BlockStateContainer(this, FACING, HALF)

    override fun createTileEntity(world: World, state: IBlockState): TileEntity? = if (hasTileEntity(state)) StatueTileEntity() else null

    override fun createStack(tile: TileEntity?): ItemStack = ItemStack(this)

    override fun getStateForPlacement(
        world: World, pos: BlockPos, facing: EnumFacing, hitX: Float, hitY: Float, hitZ: Float, meta: Int, placer: EntityLivingBase, hand: EnumHand,
    ): IBlockState = defaultState.withProperty(FACING, placer.horizontalFacing.opposite)

    override fun onBlockActivated(
        worldIn: World, pos: BlockPos, state: IBlockState, playerIn: EntityPlayer, hand: EnumHand, facing: EnumFacing, hitX: Float, hitY: Float, hitZ: Float,
    ): Boolean {
        if (worldIn.isRemote) {
            return true
        }
        val tile = worldIn.getTileEntity(lowerPos(pos, state)) as? StatueTileEntity ?: return true
        val held = playerIn.getHeldItem(hand)
        if (held.item is IGun) {
            tile.setGun(held, state)
            TACZCriteria.onItemUsedOnBlock(playerIn, registryName, held)
            held.shrink(1)
        } else if (held.isEmpty) {
            tile.dropGun(state)
        }
        return true
    }

    override fun breakBlock(worldIn: World, pos: BlockPos, state: IBlockState) {
        (worldIn.getTileEntity(pos) as? StatueTileEntity)?.dropGun(state)
        super.breakBlock(worldIn, pos, state)
    }
}
