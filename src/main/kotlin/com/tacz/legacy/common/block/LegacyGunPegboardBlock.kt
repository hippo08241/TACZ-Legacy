@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package com.tacz.legacy.common.block

import com.tacz.legacy.common.advancement.TACZCriteria
import com.tacz.legacy.common.config.GunPegboardItemConfigRead
import net.minecraft.block.Block
import com.tacz.legacy.common.block.entity.DisplayGridTileEntity
import com.tacz.legacy.common.block.entity.GunPegboardTileEntity
import net.minecraft.block.SoundType
import net.minecraft.block.material.EnumPushReaction
import net.minecraft.block.material.Material
import net.minecraft.block.properties.PropertyBool
import net.minecraft.block.properties.PropertyDirection
import net.minecraft.block.properties.PropertyEnum
import net.minecraft.block.state.BlockFaceShape
import net.minecraft.block.state.BlockStateContainer
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.init.SoundEvents
import net.minecraft.item.ItemBlock
import net.minecraft.item.ItemStack
import com.tacz.legacy.common.item.GunPegboardItem
import net.minecraft.util.NonNullList
import net.minecraft.world.ChunkCache
import net.minecraft.world.chunk.Chunk
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.BlockRenderLayer
import net.minecraft.util.EnumFacing
import net.minecraft.util.EnumHand
import net.minecraft.util.IStringSerializable
import net.minecraft.util.Mirror
import net.minecraft.util.Rotation
import net.minecraft.util.SoundCategory
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.math.Vec3d
import net.minecraft.world.IBlockAccess
import net.minecraft.world.World
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/** 洞洞板的形状：直板，或与前方垂直的洞洞板拼成转角（折面在左/右侧）。 */
internal enum class PegboardShape(private val serializedName: String) : IStringSerializable {
    STRAIGHT("straight"),
    CORNER_LEFT("corner_left"),
    CORNER_RIGHT("corner_right"),
    ;

    override fun getName(): String = serializedName

    /** 折面的朝向 */
    internal fun cornerFacing(facing: EnumFacing): EnumFacing = when (this) {
        CORNER_LEFT -> facing.rotateYCCW()
        CORNER_RIGHT -> facing.rotateY()
        STRAIGHT -> facing
    }
}

/**
 * 洞洞板（移植自上游 GunPegboardBlock，含发光版）。
 * 正面 4x4 展示格：右键放入/旋转，左键取出。贴着另一块垂直的洞洞板时自动拼成转角，折面也能挂物品。
 * 元数据只存朝向；转角形状在 [getActualState] 中按相邻方块计算，是否染色（DYED）按 TileEntity 的颜色计算。
 * 染色：合成台里与染料合成；未染色的洞洞板贴着染色的放置会继承颜色；炼药锅里的水可以洗掉颜色。
 */
internal class LegacyGunPegboardBlock(path: String, internal val glowing: Boolean) :
    LegacyBaseBlock(path, Material.IRON, SoundType.METAL), DisplayGridBlock {
    init {
        setHardness(5.0f)
        setResistance(10.0f)
        if (glowing) {
            setLightLevel(10.0f / 15.0f)
        }
        defaultState = blockState.baseState
            .withProperty(FACING, EnumFacing.NORTH)
            .withProperty(DYED, false)
            .withProperty(SHAPE, PegboardShape.STRAIGHT)
    }

    override fun createNewTileEntity(worldIn: World, meta: Int): TileEntity = GunPegboardTileEntity()

    override fun createBlockState(): BlockStateContainer = BlockStateContainer(this, FACING, DYED, SHAPE)

    override fun getStateFromMeta(meta: Int): IBlockState = defaultState.withProperty(FACING, EnumFacing.byHorizontalIndex(meta and 3))

    override fun getMetaFromState(state: IBlockState): Int = state.getValue(FACING).horizontalIndex

    override fun getActualState(state: IBlockState, worldIn: IBlockAccess, pos: BlockPos): IBlockState =
        state.withProperty(SHAPE, connectedShape(worldIn, pos, state.getValue(FACING)))
            .withProperty(DYED, colorAt(worldIn, pos) >= 0)

    // ---- 染色洞洞板的掉落物带颜色：推迟移除方块，让掉落物能读到 TileEntity ----

    override fun removedByPlayer(state: IBlockState, world: World, pos: BlockPos, player: EntityPlayer, willHarvest: Boolean): Boolean =
        if (willHarvest) true else super.removedByPlayer(state, world, pos, player, willHarvest)

    override fun harvestBlock(worldIn: World, player: EntityPlayer, pos: BlockPos, state: IBlockState, te: TileEntity?, stack: ItemStack) {
        super.harvestBlock(worldIn, player, pos, state, te, stack)
        worldIn.setBlockToAir(pos)
    }

    override fun getDrops(drops: NonNullList<ItemStack>, world: IBlockAccess, pos: BlockPos, state: IBlockState, fortune: Int) {
        val pegboard = world.getTileEntity(pos) as? GunPegboardTileEntity
        drops.add(ItemStack(this).also {
            if (pegboard != null && pegboard.color >= 0 && !pegboard.inheritedColor) GunPegboardItem.setColor(it, pegboard.color)
        })
    }

    override fun getPickBlock(state: IBlockState, target: RayTraceResult, world: World, pos: BlockPos, player: EntityPlayer): ItemStack =
        ItemStack(this).also { stack ->
            (world.getTileEntity(pos) as? GunPegboardTileEntity)?.color?.takeIf { it >= 0 }?.let { GunPegboardItem.setColor(stack, it) }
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
        val target = pos.offset(facing.opposite)
        val targetState = world.getBlockState(target)
        val placeFacing = if (targetState.block is LegacyGunPegboardBlock) {
            var targetFacing = targetState.getValue(FACING)
            val actual = targetState.getActualState(world, target)
            if (actual.getValue(SHAPE) != PegboardShape.STRAIGHT && facing == actual.getValue(SHAPE).cornerFacing(targetFacing)) {
                targetFacing = facing
            }
            // 正对板面放置时延续朝向；沿板面方向看时按玩家朝向放一块垂直的板（形成转角）
            val playerFacing = placer.horizontalFacing
            if (playerFacing.axis == targetFacing.axis) targetFacing else playerFacing.opposite
        } else if (facing.axis == EnumFacing.Axis.Y) {
            placer.horizontalFacing.opposite
        } else {
            facing
        }
        return defaultState.withProperty(FACING, placeFacing)
    }

    @SideOnly(Side.CLIENT)
    override fun getRenderLayer(): BlockRenderLayer = BlockRenderLayer.CUTOUT

    override fun getBlockFaceShape(worldIn: IBlockAccess, state: IBlockState, pos: BlockPos, face: EnumFacing): BlockFaceShape =
        BlockFaceShape.UNDEFINED

    override fun getPushReaction(state: IBlockState): EnumPushReaction = EnumPushReaction.DESTROY

    // ---- 碰撞、选择与射线检测：转角时是两块板 ----

    private fun plates(state: IBlockState): List<AxisAlignedBB> {
        val facing = state.getValue(FACING)
        val shape = state.getValue(SHAPE)
        val main = plateBox(facing)
        return if (shape == PegboardShape.STRAIGHT) listOf(main) else listOf(main, plateBox(shape.cornerFacing(facing)))
    }

    override fun getBoundingBox(state: IBlockState, source: IBlockAccess, pos: BlockPos): AxisAlignedBB =
        plates(state.getActualState(source, pos)).reduce { a, b -> a.union(b) }

    override fun addCollisionBoxToList(
        state: IBlockState,
        worldIn: World,
        pos: BlockPos,
        entityBox: AxisAlignedBB,
        collidingBoxes: MutableList<AxisAlignedBB>,
        entityIn: Entity?,
        isActualState: Boolean,
    ) {
        val actual = if (isActualState) state else state.getActualState(worldIn, pos)
        plates(actual).forEach { addCollisionBoxToList(pos, entityBox, collidingBoxes, it) }
    }

    override fun collisionRayTrace(blockState: IBlockState, worldIn: World, pos: BlockPos, start: Vec3d, end: Vec3d): RayTraceResult? =
        plates(blockState.getActualState(worldIn, pos))
            .mapNotNull { rayTrace(pos, start, end, it) }
            .minByOrNull { it.hitVec.squareDistanceTo(start) }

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
        val held = playerIn.getHeldItem(hand)
        // 手持洞洞板时交给物品放置（拼墙/转角）；潜行时不处理
        if (playerIn.isSneaking || (held.item as? ItemBlock)?.block is LegacyGunPegboardBlock) {
            return false
        }
        val actual = state.getActualState(worldIn, pos)
        val slot = slotAt(actual, hitX.toDouble(), hitY.toDouble(), hitZ.toDouble())
        if (slot < 0) {
            return false
        }
        val pegboard = worldIn.getTileEntity(pos) as? GunPegboardTileEntity ?: return false
        if (pegboard.getItem(slot).isEmpty) {
            if (!GunPegboardItemConfigRead.canPlace(held)) {
                return false
            }
            if (!worldIn.isRemote && pegboard.setItem(slot, held)) {
                TACZCriteria.onItemUsedOnBlock(playerIn, registryName, held)
                if (!playerIn.capabilities.isCreativeMode) {
                    held.shrink(1)
                }
                worldIn.playSound(null, pos, SoundEvents.ENTITY_ITEMFRAME_ADD_ITEM, SoundCategory.BLOCKS, 1.0f, 1.0f)
            }
            return true
        }
        if (!worldIn.isRemote && pegboard.rotateItem(slot)) {
            worldIn.playSound(null, pos, SoundEvents.ENTITY_ITEMFRAME_ROTATE_ITEM, SoundCategory.BLOCKS, 1.0f, 1.0f)
        }
        return true
    }

    override fun takeItem(world: World, pos: BlockPos, state: IBlockState, player: EntityPlayer, hitX: Double, hitY: Double, hitZ: Double): Boolean {
        val slot = slotAt(state.getActualState(world, pos), hitX, hitY, hitZ)
        if (slot < 0) {
            return false
        }
        val pegboard = world.getTileEntity(pos) as? GunPegboardTileEntity ?: return false
        if (pegboard.getItem(slot).isEmpty) {
            return false
        }
        if (!world.isRemote) {
            val shouldDrop = !player.capabilities.isCreativeMode || player.isSneaking
            if (if (shouldDrop) pegboard.dropItem(slot) else pegboard.removeItem(slot)) {
                world.playSound(null, pos, SoundEvents.ENTITY_ITEMFRAME_REMOVE_ITEM, SoundCategory.BLOCKS, 1.0f, 1.0f)
            }
        }
        return true
    }

    override fun highlightBox(world: World, pos: BlockPos, state: IBlockState, hitX: Double, hitY: Double, hitZ: Double): AxisAlignedBB? {
        val actual = state.getActualState(world, pos)
        val slot = slotAt(actual, hitX, hitY, hitZ)
        if (slot < 0) {
            return null
        }
        return DisplayGridGeometry.slotBox(slotFacing(actual, slot), slot % DisplayGridTileEntity.SLOTS_PER_FACE)
    }

    /** 转角形状随相邻洞洞板变化：被折面挡住或消失的展示格里的物品掉落（上游 GunPegboardBlockEntity.setBlockState） */
    override fun neighborChanged(state: IBlockState, worldIn: World, pos: BlockPos, blockIn: Block, fromPos: BlockPos) {
        super.neighborChanged(state, worldIn, pos, blockIn, fromPos)
        if (!worldIn.isRemote && worldIn.isAreaLoaded(pos, 1)) {
            (worldIn.getTileEntity(pos) as? GunPegboardTileEntity)?.updateShape(state.getActualState(worldIn, pos))
        }
    }

    override fun breakBlock(worldIn: World, pos: BlockPos, state: IBlockState) {
        (worldIn.getTileEntity(pos) as? GunPegboardTileEntity)?.dropAllItems(state)
        super.breakBlock(worldIn, pos, state)
    }

    internal companion object {
        internal val FACING: PropertyDirection = PropertyDirection.create("facing", EnumFacing.Plane.HORIZONTAL)
        internal val DYED: PropertyBool = PropertyBool.create("dyed")
        internal val SHAPE: PropertyEnum<PegboardShape> = PropertyEnum.create("shape", PegboardShape::class.java)

        /** 方块所在位置的染色颜色；渲染线程里读取时不创建 TileEntity */
        internal fun colorAt(world: IBlockAccess, pos: BlockPos): Int {
            val te = if (world is ChunkCache) world.getTileEntity(pos, Chunk.EnumCreateEntityType.CHECK) else world.getTileEntity(pos)
            return (te as? GunPegboardTileEntity)?.color ?: -1
        }

        private fun plateBox(facing: EnumFacing): AxisAlignedBB = when (facing) {
            EnumFacing.SOUTH -> AxisAlignedBB(0.0, 0.0, 0.0, 1.0, 1.0, 3.0 / 16.0)
            EnumFacing.WEST -> AxisAlignedBB(13.0 / 16.0, 0.0, 0.0, 1.0, 1.0, 1.0)
            EnumFacing.EAST -> AxisAlignedBB(0.0, 0.0, 0.0, 3.0 / 16.0, 1.0, 1.0)
            else -> AxisAlignedBB(0.0, 0.0, 13.0 / 16.0, 1.0, 1.0, 1.0)
        }

        /** 折面位于前方垂直洞洞板的一侧；该侧已有同朝向直板相连时不转角 */
        private fun connectedShape(world: IBlockAccess, pos: BlockPos, facing: EnumFacing): PegboardShape {
            val front = world.getBlockState(pos.offset(facing))
            if (front.block !is LegacyGunPegboardBlock) {
                return PegboardShape.STRAIGHT
            }
            val otherFacing = front.getValue(FACING)
            if (otherFacing == facing.rotateYCCW() && !hasStraight(world, pos.offset(facing.rotateY()), facing)) {
                return PegboardShape.CORNER_LEFT
            }
            if (otherFacing == facing.rotateY() && !hasStraight(world, pos.offset(facing.rotateYCCW()), facing)) {
                return PegboardShape.CORNER_RIGHT
            }
            return PegboardShape.STRAIGHT
        }

        private fun hasStraight(world: IBlockAccess, pos: BlockPos, facing: EnumFacing): Boolean {
            val neighbor = world.getBlockState(pos)
            return neighbor.block is LegacyGunPegboardBlock && neighbor.getValue(FACING) == facing
        }

        internal fun slotFacing(actualState: IBlockState, slot: Int): EnumFacing {
            val facing = actualState.getValue(FACING)
            val shape = actualState.getValue(SHAPE)
            return if (slot < DisplayGridTileEntity.SLOTS_PER_FACE || shape == PegboardShape.STRAIGHT) facing else shape.cornerFacing(facing)
        }

        /** 转角时两个面各有一列被另一面挡住 */
        internal fun isSlotActive(actualState: IBlockState, slot: Int): Boolean {
            if (slot < 0 || slot >= DisplayGridTileEntity.SLOTS_PER_FACE * 2) {
                return false
            }
            val secondFace = slot >= DisplayGridTileEntity.SLOTS_PER_FACE
            val shape = actualState.getValue(SHAPE)
            if (shape == PegboardShape.STRAIGHT) {
                return !secondFace
            }
            val column = slot % DisplayGridTileEntity.GRID_SIZE
            val blockedColumn = if ((shape == PegboardShape.CORNER_LEFT) == secondFace) 0 else DisplayGridTileEntity.GRID_SIZE - 1
            return column != blockedColumn
        }

        internal fun slotAt(actualState: IBlockState, x: Double, y: Double, z: Double): Int {
            var facing = actualState.getValue(FACING)
            var faceOffset = 0
            if (actualState.getValue(SHAPE) != PegboardShape.STRAIGHT && !DisplayGridGeometry.onDisplayFace(facing, x, z)) {
                facing = slotFacing(actualState, DisplayGridTileEntity.SLOTS_PER_FACE)
                if (!DisplayGridGeometry.onDisplayFace(facing, x, z)) {
                    return -1
                }
                faceOffset = DisplayGridTileEntity.SLOTS_PER_FACE
            }
            val local = DisplayGridGeometry.faceSlot(facing, x, y, z)
            if (local < 0) {
                return -1
            }
            val slot = faceOffset + local
            return if (isSlotActive(actualState, slot)) slot else -1
        }
    }
}

/** 展示类方块的左键取出与准星高亮（[com.tacz.legacy.common.event.BlockInteractionEvents]、客户端高亮使用）。 */
internal interface DisplayGridBlock {
    fun takeItem(world: World, pos: BlockPos, state: IBlockState, player: EntityPlayer, hitX: Double, hitY: Double, hitZ: Double): Boolean

    /** 准星所指展示格的高亮框（方块内坐标）；返回 null 时按普通方块高亮 */
    fun highlightBox(world: World, pos: BlockPos, state: IBlockState, hitX: Double, hitY: Double, hitZ: Double): AxisAlignedBB?
}

/** 展示面的网格几何：板厚 3/16，展示格在板面前方。 */
internal object DisplayGridGeometry {
    private const val PLATE_THICKNESS: Double = 3.0 / 16.0

    /** 展示面横向坐标 u（从展示面自身看从右到左，与上游一致） */
    private fun faceU(facing: EnumFacing, x: Double, z: Double): Double = when (facing) {
        EnumFacing.SOUTH -> 1.0 - x
        EnumFacing.EAST -> z
        EnumFacing.WEST -> 1.0 - z
        else -> x
    }

    /** 某个展示面内的格子编号 0~15，行从下往上 */
    internal fun faceSlot(facing: EnumFacing, x: Double, y: Double, z: Double): Int {
        val u = faceU(facing, x, z)
        if (u < 0 || u >= 1 || y < 0 || y >= 1) {
            return -1
        }
        val grid = DisplayGridTileEntity.GRID_SIZE
        val col = minOf((u * grid).toInt(), grid - 1)
        val row = minOf((y * grid).toInt(), grid - 1)
        return row * grid + col
    }

    /** 命中点是否在该展示面的板面上 */
    internal fun onDisplayFace(facing: EnumFacing, x: Double, z: Double): Boolean {
        val depth = when (facing) {
            EnumFacing.SOUTH -> z
            EnumFacing.EAST -> x
            EnumFacing.WEST -> 1.0 - x
            else -> 1.0 - z
        }
        return Math.abs(depth - PLATE_THICKNESS) < 0.01
    }

    internal fun slotBox(facing: EnumFacing, faceSlot: Int): AxisAlignedBB {
        val grid = DisplayGridTileEntity.GRID_SIZE
        val row = faceSlot / grid
        val col = faceSlot % grid
        val minU = col / grid.toDouble()
        val maxU = (col + 1) / grid.toDouble()
        val minY = row / grid.toDouble()
        val maxY = (row + 1) / grid.toDouble()
        val near = PLATE_THICKNESS + 0.004
        val far = near + 0.0125
        val box = when (facing) {
            EnumFacing.SOUTH -> AxisAlignedBB(1.0 - maxU, minY, near, 1.0 - minU, maxY, far)
            EnumFacing.EAST -> AxisAlignedBB(near, minY, minU, far, maxY, maxU)
            EnumFacing.WEST -> AxisAlignedBB(1.0 - far, minY, 1.0 - maxU, 1.0 - near, maxY, 1.0 - minU)
            else -> AxisAlignedBB(minU, minY, 1.0 - far, maxU, maxY, 1.0 - near)
        }
        return box.grow(0.002)
    }
}
