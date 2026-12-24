@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package com.tacz.legacy.common.block

import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.block.entity.GunDisplayCaseTileEntity
import net.minecraft.block.SoundType
import net.minecraft.block.material.EnumPushReaction
import net.minecraft.block.material.Material
import net.minecraft.block.properties.PropertyBool
import net.minecraft.block.properties.PropertyDirection
import net.minecraft.block.state.BlockFaceShape
import net.minecraft.block.state.BlockStateContainer
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.init.SoundEvents
import net.minecraft.item.ItemStack
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.BlockRenderLayer
import net.minecraft.util.EnumFacing
import net.minecraft.util.EnumHand
import net.minecraft.util.Mirror
import net.minecraft.util.Rotation
import net.minecraft.util.SoundCategory
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.BlockPos
import net.minecraft.util.text.TextComponentKeybind
import net.minecraft.util.text.TextComponentString
import net.minecraft.util.text.TextComponentTranslation
import net.minecraft.util.text.TextFormatting
import net.minecraft.world.IBlockAccess
import net.minecraft.world.World
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import java.util.ArrayDeque

/**
 * 总枪展示柜（移植自上游 GunDisplayCaseBlock）。
 * - 正面 4x4 共 16 个展示格，解锁状态下右键放入/旋转、左键取出；Shift+右键锁定/解锁（相连的展示柜一起切换）
 * - 同朝向相邻的展示柜自动连成一体（玻璃与边框按相连方向拼接）
 *
 * 1.12 的元数据只存朝向与锁定状态；四个方向的连接在 [getActualState] 中按相邻方块计算。
 * 上游放置时按 Shift 可以不与相邻展示柜相连，这里没有保留这个细节。
 */
internal class LegacyGunDisplayCaseBlock(path: String) : LegacyBaseBlock(path, Material.IRON, SoundType.GLASS) {
    init {
        setHardness(0.5f)
        // 1.12 的爆炸抗性 = resistance * 3 / 5；上游为 1200
        setResistance(2000.0f)
        defaultState = blockState.baseState
            .withProperty(FACING, EnumFacing.NORTH)
            .withProperty(LOCKED, true)
            .withProperty(LEFT, false)
            .withProperty(RIGHT, false)
            .withProperty(UP, false)
            .withProperty(DOWN, false)
    }

    override fun createNewTileEntity(worldIn: World, meta: Int): TileEntity = GunDisplayCaseTileEntity()

    override fun createBlockState(): BlockStateContainer = BlockStateContainer(this, FACING, LOCKED, LEFT, RIGHT, UP, DOWN)

    override fun getStateFromMeta(meta: Int): IBlockState =
        defaultState
            .withProperty(FACING, EnumFacing.byHorizontalIndex(meta and 3))
            .withProperty(LOCKED, (meta and 4) != 0)

    override fun getMetaFromState(state: IBlockState): Int =
        state.getValue(FACING).horizontalIndex or (if (state.getValue(LOCKED)) 4 else 0)

    override fun getActualState(state: IBlockState, worldIn: IBlockAccess, pos: BlockPos): IBlockState {
        val facing = state.getValue(FACING)
        return state
            .withProperty(LEFT, connects(worldIn, pos, facing, leftOf(facing)))
            .withProperty(RIGHT, connects(worldIn, pos, facing, rightOf(facing)))
            .withProperty(UP, connects(worldIn, pos, facing, EnumFacing.UP))
            .withProperty(DOWN, connects(worldIn, pos, facing, EnumFacing.DOWN))
    }

    override fun withRotation(state: IBlockState, rot: Rotation): IBlockState =
        state.withProperty(FACING, rot.rotate(state.getValue(FACING)))

    override fun withMirror(state: IBlockState, mirrorIn: Mirror): IBlockState =
        state.withRotation(mirrorIn.toRotation(state.getValue(FACING)))

    override fun getStateForPlacement(
        world: World,
        pos: BlockPos,
        facing: EnumFacing,
        hitX: Float,
        hitY: Float,
        hitZ: Float,
        meta: Int,
        placer: EntityLivingBase,
        hand: EnumHand,
    ): IBlockState {
        // 贴着另一个展示柜放时沿用它的朝向，便于拼成一面墙；否则正面朝向被点击的面（点在地面/天花板上时朝向玩家）
        val clicked = world.getBlockState(pos.offset(facing.opposite))
        val placeFacing = when {
            clicked.block is LegacyGunDisplayCaseBlock -> clicked.getValue(FACING)
            facing.axis == EnumFacing.Axis.Y -> placer.horizontalFacing.opposite
            else -> facing
        }
        return defaultState.withProperty(FACING, placeFacing)
    }

    @SideOnly(Side.CLIENT)
    override fun getRenderLayer(): BlockRenderLayer = BlockRenderLayer.CUTOUT

    override fun getBlockFaceShape(worldIn: IBlockAccess, state: IBlockState, pos: BlockPos, face: EnumFacing): BlockFaceShape =
        BlockFaceShape.UNDEFINED

    override fun getPushReaction(state: IBlockState): EnumPushReaction = EnumPushReaction.DESTROY

    // ---- 碰撞与选择框 ----

    override fun getBoundingBox(state: IBlockState, source: IBlockAccess, pos: BlockPos): AxisAlignedBB {
        val facing = state.getValue(FACING)
        return if (state.getValue(LOCKED)) lockedShape(facing) else backPanelShape(facing)
    }

    override fun addCollisionBoxToList(
        state: IBlockState,
        worldIn: World,
        pos: BlockPos,
        entityBox: AxisAlignedBB,
        collidingBoxes: MutableList<AxisAlignedBB>,
        entityIn: Entity?,
        isActualState: Boolean,
    ) {
        val facing = state.getValue(FACING)
        if (state.getValue(LOCKED)) {
            addCollisionBoxToList(pos, entityBox, collidingBoxes, lockedShape(facing))
            return
        }
        // 解锁时玻璃门打开：只剩背板和四周边框
        openShape(facing).forEach { addCollisionBoxToList(pos, entityBox, collidingBoxes, it) }
    }

    // ---- 交互 ----

    override fun onBlockActivated(
        worldIn: World,
        pos: BlockPos,
        state: IBlockState,
        playerIn: EntityPlayer,
        hand: EnumHand,
        facing: EnumFacing,
        hitX: Float,
        hitY: Float,
        hitZ: Float,
    ): Boolean {
        if (hand != EnumHand.MAIN_HAND) {
            return false
        }
        val held = playerIn.getHeldItem(hand)
        val holdingGun = held.item is IGun
        if (playerIn.isSneaking) {
            if (holdingGun) {
                return false
            }
            toggleLock(worldIn, pos, state)
            return true
        }
        if (state.getValue(LOCKED)) {
            if (!worldIn.isRemote && held.isEmpty) {
                playerIn.sendStatusMessage(lockHint(locked = true), true)
            }
            return held.isEmpty || holdingGun
        }
        val slot = slotAt(state, hitX.toDouble(), hitY.toDouble(), hitZ.toDouble())
        if (slot < 0) {
            return false
        }
        val displayCase = worldIn.getTileEntity(pos) as? GunDisplayCaseTileEntity ?: return false
        val stored = displayCase.getItem(slot)
        if (stored.isEmpty) {
            if (held.isEmpty) {
                if (!worldIn.isRemote) {
                    playerIn.sendStatusMessage(lockHint(locked = false), true)
                }
                return true
            }
            if (!canPlace(held)) {
                return false
            }
            if (!worldIn.isRemote && displayCase.setItem(slot, held)) {
                if (!playerIn.capabilities.isCreativeMode) {
                    held.shrink(1)
                }
                worldIn.playSound(null, pos, SoundEvents.ENTITY_ITEMFRAME_ADD_ITEM, SoundCategory.BLOCKS, 1.0f, 1.0f)
            }
            return true
        }
        if (!worldIn.isRemote && displayCase.rotateItem(slot)) {
            worldIn.playSound(null, pos, SoundEvents.ENTITY_ITEMFRAME_ROTATE_ITEM, SoundCategory.BLOCKS, 1.0f, 1.0f)
        }
        return true
    }

    /** 左键取出（由 [com.tacz.legacy.common.event.GunDisplayCaseEvents] 调用）：生存模式掉落，创造模式直接移除（潜行时也掉落） */
    internal fun takeItem(world: World, pos: BlockPos, state: IBlockState, player: EntityPlayer, hitX: Double, hitY: Double, hitZ: Double): Boolean {
        if (state.getValue(LOCKED)) {
            return false
        }
        val slot = slotAt(state, hitX, hitY, hitZ)
        if (slot < 0) {
            return false
        }
        val displayCase = world.getTileEntity(pos) as? GunDisplayCaseTileEntity ?: return false
        if (displayCase.getItem(slot).isEmpty) {
            return false
        }
        if (!world.isRemote) {
            val shouldDrop = !player.capabilities.isCreativeMode || player.isSneaking
            if (if (shouldDrop) displayCase.dropItem(slot) else displayCase.removeItem(slot)) {
                world.playSound(null, pos, SoundEvents.ENTITY_ITEMFRAME_REMOVE_ITEM, SoundCategory.BLOCKS, 1.0f, 1.0f)
            }
        }
        return true
    }

    override fun breakBlock(worldIn: World, pos: BlockPos, state: IBlockState) {
        (worldIn.getTileEntity(pos) as? GunDisplayCaseTileEntity)?.dropAllItems()
        super.breakBlock(worldIn, pos, state)
    }

    private fun toggleLock(world: World, start: BlockPos, startState: IBlockState) {
        if (world.isRemote) {
            return
        }
        val locked = !startState.getValue(LOCKED)
        val facing = startState.getValue(FACING)
        // 相连的展示柜（同朝向、上下左右相邻）一起切换
        val queue = ArrayDeque<BlockPos>().apply { add(start) }
        val visited = HashSet<BlockPos>()
        while (queue.isNotEmpty() && visited.size < MAX_GROUP_TOGGLE) {
            val pos = queue.removeFirst()
            if (!visited.add(pos)) {
                continue
            }
            val state = world.getBlockState(pos)
            if (state.block !== this || state.getValue(FACING) != facing) {
                continue
            }
            if (state.getValue(LOCKED) != locked) {
                world.setBlockState(pos, state.withProperty(LOCKED, locked), 2)
            }
            for (direction in arrayOf(leftOf(facing), rightOf(facing), EnumFacing.UP, EnumFacing.DOWN)) {
                queue.add(pos.offset(direction))
            }
        }
        world.playSound(null, start, SoundEvents.BLOCK_IRON_DOOR_OPEN, SoundCategory.BLOCKS, 0.8f, if (locked) 0.9f else 1.1f)
    }

    internal companion object {
        internal val FACING: PropertyDirection = PropertyDirection.create("facing", EnumFacing.Plane.HORIZONTAL)
        internal val LOCKED: PropertyBool = PropertyBool.create("locked")
        internal val LEFT: PropertyBool = PropertyBool.create("left")
        internal val RIGHT: PropertyBool = PropertyBool.create("right")
        internal val UP: PropertyBool = PropertyBool.create("up")
        internal val DOWN: PropertyBool = PropertyBool.create("down")

        private const val MAX_GROUP_TOGGLE: Int = 512
        internal const val GRID_SIZE: Int = 4
        internal const val SLOT_COUNT: Int = GRID_SIZE * GRID_SIZE
        private const val BACK_PANEL_THICKNESS: Double = 3.0 / 16.0

        internal fun leftOf(facing: EnumFacing): EnumFacing = facing.rotateYCCW()

        internal fun rightOf(facing: EnumFacing): EnumFacing = facing.rotateY()

        private fun connects(world: IBlockAccess, pos: BlockPos, facing: EnumFacing, direction: EnumFacing): Boolean {
            val neighbor = world.getBlockState(pos.offset(direction))
            return neighbor.block is LegacyGunDisplayCaseBlock && neighbor.getValue(FACING) == facing
        }

        /** 与上游一致：枪械、配件、弹药、弹药盒可以放入 */
        internal fun canPlace(stack: ItemStack): Boolean {
            val item = stack.item
            return item is IGun || item is IAttachment || item is IAmmo || item is IAmmoBox
        }

        /** 方块内坐标（0~1）→ 展示格编号；行从下往上、列从正面看从左往右 */
        internal fun slotAt(state: IBlockState, x: Double, y: Double, z: Double): Int {
            val u = when (state.getValue(FACING)) {
                EnumFacing.SOUTH -> 1.0 - x
                EnumFacing.EAST -> z
                EnumFacing.WEST -> 1.0 - z
                else -> x
            }
            if (u < 0 || u >= 1 || y < 0 || y >= 1) {
                return -1
            }
            val col = minOf((u * GRID_SIZE).toInt(), GRID_SIZE - 1)
            val row = minOf((y * GRID_SIZE).toInt(), GRID_SIZE - 1)
            return row * GRID_SIZE + col
        }

        /** 展示格在背板前的高亮框（方块内坐标） */
        internal fun slotBox(state: IBlockState, slot: Int): AxisAlignedBB {
            val row = slot / GRID_SIZE
            val col = slot % GRID_SIZE
            val minU = col / GRID_SIZE.toDouble()
            val maxU = (col + 1) / GRID_SIZE.toDouble()
            val minY = row / GRID_SIZE.toDouble()
            val maxY = (row + 1) / GRID_SIZE.toDouble()
            val near = BACK_PANEL_THICKNESS + 0.004
            val far = near + 0.0125
            val box = when (state.getValue(FACING)) {
                EnumFacing.SOUTH -> AxisAlignedBB(1.0 - maxU, minY, near, 1.0 - minU, maxY, far)
                EnumFacing.EAST -> AxisAlignedBB(near, minY, minU, far, maxY, maxU)
                EnumFacing.WEST -> AxisAlignedBB(1.0 - far, minY, 1.0 - maxU, 1.0 - near, maxY, 1.0 - minU)
                else -> AxisAlignedBB(minU, minY, 1.0 - far, maxU, maxY, 1.0 - near)
            }
            return box.grow(0.002)
        }

        private fun box(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int): AxisAlignedBB =
            AxisAlignedBB(x0 / 16.0, y0 / 16.0, z0 / 16.0, x1 / 16.0, y1 / 16.0, z1 / 16.0)

        private fun lockedShape(facing: EnumFacing): AxisAlignedBB = when (facing) {
            EnumFacing.SOUTH -> box(0, 0, 0, 16, 16, 12)
            EnumFacing.WEST -> box(4, 0, 0, 16, 16, 16)
            EnumFacing.EAST -> box(0, 0, 0, 12, 16, 16)
            else -> box(0, 0, 4, 16, 16, 16)
        }

        private fun backPanelShape(facing: EnumFacing): AxisAlignedBB = when (facing) {
            EnumFacing.SOUTH -> box(0, 0, 0, 16, 16, 3)
            EnumFacing.WEST -> box(13, 0, 0, 16, 16, 16)
            EnumFacing.EAST -> box(0, 0, 0, 3, 16, 16)
            else -> box(0, 0, 13, 16, 16, 16)
        }

        private fun openShape(facing: EnumFacing): List<AxisAlignedBB> = listOf(backPanelShape(facing)) + when (facing) {
            EnumFacing.SOUTH -> listOf(box(0, 0, 0, 1, 16, 12), box(15, 0, 0, 16, 16, 12), box(0, 0, 0, 16, 1, 12), box(0, 15, 0, 16, 16, 12))
            EnumFacing.WEST -> listOf(box(4, 0, 0, 16, 16, 1), box(4, 0, 15, 16, 16, 16), box(4, 0, 0, 16, 1, 16), box(4, 15, 0, 16, 16, 16))
            EnumFacing.EAST -> listOf(box(0, 0, 0, 12, 16, 1), box(0, 0, 15, 12, 16, 16), box(0, 0, 0, 12, 1, 16), box(0, 15, 0, 12, 16, 16))
            else -> listOf(box(0, 0, 4, 1, 16, 16), box(15, 0, 4, 16, 16, 16), box(0, 0, 4, 16, 1, 16), box(0, 15, 4, 16, 16, 16))
        }

        /** 锁定提示：按键名由客户端按自己的键位解析 */
        private fun lockHint(locked: Boolean): TextComponentTranslation {
            val chord = TextComponentKeybind("key.sneak").appendSibling(TextComponentString(" + ")).appendSibling(TextComponentKeybind("key.use"))
            return TextComponentTranslation(
                if (locked) "gui.tacz.display_case.locked_hint" else "gui.tacz.display_case.unlocked_hint",
                chord,
            ).apply { style.color = TextFormatting.YELLOW }
        }
    }
}
