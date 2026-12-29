@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package com.tacz.legacy.common.block

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.common.block.entity.AmmoStorageTileEntity
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.gui.LegacyGuiIds
import com.tacz.legacy.common.item.LegacyItems
import net.minecraft.block.SoundType
import net.minecraft.block.material.EnumPushReaction
import net.minecraft.block.material.Material
import net.minecraft.block.properties.PropertyDirection
import net.minecraft.block.state.BlockStateContainer
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.init.SoundEvents
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.EnumFacing
import net.minecraft.util.EnumHand
import net.minecraft.util.Mirror
import net.minecraft.util.NonNullList
import net.minecraft.util.Rotation
import net.minecraft.util.SoundCategory
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.text.TextComponentTranslation
import net.minecraft.world.IBlockAccess
import net.minecraft.world.World

/**
 * 弹药储存箱（移植自上游 AmmoStorageBlock）：铁/金/钻石三种容量。
 * - 空手或拿其他物品右键：打开储存界面
 * - 拿弹药盒右键：从储存箱补满弹药盒；潜行右键：把弹药盒里的弹药倒进储存箱
 * - 拆下时保留内容（物品带 BlockEntityTag，放下后自动恢复）
 */
internal class LegacyAmmoStorageBlock(path: String, internal val capacityStacks: Int) : LegacyBaseBlock(path, Material.IRON, SoundType.METAL) {
    init {
        setHardness(2.0f)
        // 新版本的爆炸抗性 2.0
        setResistance(10.0f / 3.0f)
        defaultState = blockState.baseState.withProperty(FACING, EnumFacing.NORTH)
    }

    override fun createNewTileEntity(worldIn: World, meta: Int): TileEntity = AmmoStorageTileEntity()

    override fun createBlockState(): BlockStateContainer = BlockStateContainer(this, FACING)

    override fun getStateFromMeta(meta: Int): IBlockState = defaultState.withProperty(FACING, EnumFacing.byHorizontalIndex(meta and 3))

    override fun getMetaFromState(state: IBlockState): Int = state.getValue(FACING).horizontalIndex

    override fun withRotation(state: IBlockState, rot: Rotation): IBlockState = state.withProperty(FACING, rot.rotate(state.getValue(FACING)))

    override fun withMirror(state: IBlockState, mirrorIn: Mirror): IBlockState = state.withRotation(mirrorIn.toRotation(state.getValue(FACING)))

    override fun isOpaqueCube(state: IBlockState): Boolean = true

    override fun isFullCube(state: IBlockState): Boolean = true

    override fun getStateForPlacement(
        world: World, pos: BlockPos, facing: EnumFacing, hitX: Float, hitY: Float, hitZ: Float, meta: Int, placer: EntityLivingBase, hand: EnumHand,
    ): IBlockState = defaultState.withProperty(FACING, placer.horizontalFacing.opposite)

    override fun getPushReaction(state: IBlockState): EnumPushReaction = EnumPushReaction.DESTROY

    override fun onBlockActivated(
        worldIn: World, pos: BlockPos, state: IBlockState, playerIn: EntityPlayer, hand: EnumHand, facing: EnumFacing, hitX: Float, hitY: Float, hitZ: Float,
    ): Boolean {
        val storage = worldIn.getTileEntity(pos) as? AmmoStorageTileEntity ?: return false
        val held = playerIn.getHeldItem(hand)
        val ammoBox = held.item as? IAmmoBox
        if (ammoBox != null) {
            if (!worldIn.isRemote) {
                if (playerIn.isSneaking) unloadAmmoBox(storage, held, ammoBox, playerIn) else fillAmmoBox(storage, held, ammoBox, playerIn)
            }
            return true
        }
        if (hand != EnumHand.MAIN_HAND) {
            return false
        }
        if (!worldIn.isRemote) {
            playerIn.openGui(TACZLegacy, LegacyGuiIds.AMMO_STORAGE, worldIn, pos.x, pos.y, pos.z)
        }
        return true
    }

    private fun fillAmmoBox(storage: AmmoStorageTileEntity, boxStack: ItemStack, ammoBox: IAmmoBox, player: EntityPlayer) {
        val ammoId = ammoBox.getAmmoId(boxStack)
        if (ammoId == DefaultAssets.EMPTY_AMMO_ID) {
            player.sendStatusMessage(TextComponentTranslation("message.tacz.ammo_storage.ammo_box_empty"), true)
            return
        }
        if (ammoBox.isCreative(boxStack)) {
            return
        }
        val stackSize = ItemStack(LegacyItems.AMMO).also { LegacyItems.AMMO.setAmmoId(it, ammoId) }.maxStackSize
        val max = stackSize * LegacyConfigManager.server.ammoBoxStackSize * (ammoBox.getAmmoLevel(boxStack) + 1)
        val current = ammoBox.getAmmoCount(boxStack)
        val need = (max - current).coerceAtLeast(0)
        if (need <= 0) {
            return
        }
        val extracted = storage.extractAmmo(ammoId, need, false)
        if (extracted.isEmpty) {
            player.sendStatusMessage(TextComponentTranslation("message.tacz.ammo_storage.no_ammo_box_stock"), true)
            return
        }
        ammoBox.setAmmoCount(boxStack, current + extracted.count)
        player.sendStatusMessage(TextComponentTranslation("message.tacz.ammo_storage.picked", extracted.displayName, extracted.count), true)
        player.world.playSound(null, player.position, SoundEvents.ITEM_ARMOR_EQUIP_IRON, SoundCategory.PLAYERS, 0.8f, 1.0f)
    }

    private fun unloadAmmoBox(storage: AmmoStorageTileEntity, boxStack: ItemStack, ammoBox: IAmmoBox, player: EntityPlayer) {
        val ammoId = ammoBox.getAmmoId(boxStack)
        val count = ammoBox.getAmmoCount(boxStack)
        if (ammoId == DefaultAssets.EMPTY_AMMO_ID || count <= 0 || ammoBox.isCreative(boxStack)) {
            return
        }
        val ammo = ItemStack(LegacyItems.AMMO).also { (it.item as IAmmo).setAmmoId(it, ammoId) }
        ammo.count = count
        val inserted = storage.inventory.insert(ammo, false)
        if (inserted <= 0) {
            return
        }
        val left = count - inserted
        ammoBox.setAmmoCount(boxStack, left)
        if (left <= 0) {
            ammoBox.setAmmoId(boxStack, DefaultAssets.EMPTY_AMMO_ID)
        }
        player.sendStatusMessage(TextComponentTranslation("message.tacz.ammo_storage.unloaded", ammo.displayName, inserted), true)
        player.world.playSound(null, player.position, SoundEvents.ENTITY_ITEMFRAME_REMOVE_ITEM, SoundCategory.PLAYERS, 0.8f, 1.0f)
    }

    // ---- 拆除时保留内容：推迟移除方块，让掉落物能读到 TileEntity ----

    override fun removedByPlayer(state: IBlockState, world: World, pos: BlockPos, player: EntityPlayer, willHarvest: Boolean): Boolean =
        if (willHarvest) true else super.removedByPlayer(state, world, pos, player, willHarvest)

    override fun harvestBlock(
        worldIn: World, player: EntityPlayer, pos: BlockPos, state: IBlockState, te: TileEntity?, stack: ItemStack,
    ) {
        super.harvestBlock(worldIn, player, pos, state, te, stack)
        worldIn.setBlockToAir(pos)
    }

    override fun getDrops(drops: NonNullList<ItemStack>, world: IBlockAccess, pos: BlockPos, state: IBlockState, fortune: Int) {
        drops.add(stackWithContents(world.getTileEntity(pos) as? AmmoStorageTileEntity))
    }

    /** 与上游一样被炸毁时必定掉落，里面的弹药不会丢失 */
    override fun dropBlockAsItemWithChance(worldIn: World, pos: BlockPos, state: IBlockState, chance: Float, fortune: Int): Unit =
        super.dropBlockAsItemWithChance(worldIn, pos, state, 1.0f, fortune)

    override fun getPickBlock(state: IBlockState, target: RayTraceResult, world: World, pos: BlockPos, player: EntityPlayer): ItemStack =
        stackWithContents(world.getTileEntity(pos) as? AmmoStorageTileEntity)

    private fun stackWithContents(storage: AmmoStorageTileEntity?): ItemStack {
        val stack = ItemStack(this)
        if (storage != null && storage.contents().isNotEmpty()) {
            val data = NBTTagCompound()
            storage.writeContents(data)
            stack.setTagInfo(BLOCK_ENTITY_TAG, data)
        }
        return stack
    }

    override fun hasComparatorInputOverride(state: IBlockState): Boolean = true

    override fun getComparatorInputOverride(blockState: IBlockState, worldIn: World, pos: BlockPos): Int =
        (worldIn.getTileEntity(pos) as? AmmoStorageTileEntity)?.inventory?.comparatorSignal() ?: 0

    internal companion object {
        internal val FACING: PropertyDirection = PropertyDirection.create("facing", EnumFacing.Plane.HORIZONTAL)
        internal const val IRON_CAPACITY_STACKS: Int = 216
        internal const val GOLD_CAPACITY_STACKS: Int = 432
        internal const val DIAMOND_CAPACITY_STACKS: Int = 864
        internal const val BLOCK_ENTITY_TAG: String = "BlockEntityTag"
    }
}
