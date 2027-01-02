package com.tacz.legacy.common.block.entity

import com.tacz.legacy.common.block.PegboardShape
import net.minecraft.entity.item.EntityItem
import net.minecraft.util.Mirror
import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import com.tacz.legacy.common.block.LegacyGunPegboardBlock
import net.minecraft.block.state.IBlockState
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagList
import net.minecraft.network.NetworkManager
import net.minecraft.network.play.server.SPacketUpdateTileEntity
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.BlockPos
import net.minecraft.world.World
import net.minecraftforge.common.util.Constants

/**
 * 展示类方块（展示柜、洞洞板）的共同部分：按 4x4 网格编号的展示格，每格一件物品和 0~7 的旋转（每级 45 度）。
 * 每个展示面占 16 个连续编号；洞洞板转角时第二面使用 16~31。
 */
internal abstract class DisplayGridTileEntity(internal val slotCount: Int) : TileEntity() {
    protected val items: Array<ItemStack> = Array(slotCount) { ItemStack.EMPTY }
    private val rotations: ByteArray = ByteArray(slotCount)

    /** 该格当前是否可用（洞洞板转角时部分列被折面挡住） */
    internal open fun isSlotActive(slot: Int): Boolean = slot in 0 until slotCount

    /** 该格所在展示面的朝向 */
    internal abstract fun slotFacing(slot: Int): EnumFacing

    /** 物品是否以满亮度显示 */
    internal abstract val isDisplayGlowing: Boolean

    internal fun getItem(slot: Int): ItemStack = if (isSlotActive(slot)) items[slot] else ItemStack.EMPTY

    /** 逐个处理能看到的物品和它的朝向，每帧绘制时使用 */
    internal open fun forEachVisibleItem(action: (slot: Int, stack: ItemStack, facing: EnumFacing) -> Unit) {
        for (slot in items.indices) {
            if (hasItem(slot) && isSlotActive(slot)) {
                action(slot, items[slot], slotFacing(slot))
            }
        }
    }

    internal fun getRotation(slot: Int): Int = if (slot in 0 until slotCount) rotations[slot].toInt() and 7 else 0

    internal open fun setItem(slot: Int, stack: ItemStack): Boolean {
        if (!isSlotActive(slot) || !items[slot].isEmpty || stack.isEmpty) {
            return false
        }
        items[slot] = stack.copy().apply { count = 1 }
        rotations[slot] = 0
        update()
        return true
    }

    /** 一次放满几个空格子，只同步一次（上游 GunPegboardBlockEntity.setItems）；有一格放不了就全部不放 */
    internal open fun setItems(stacks: Map<Int, ItemStack>): Boolean {
        if (stacks.isEmpty() || stacks.any { (slot, stack) -> !isSlotActive(slot) || !items[slot].isEmpty || stack.isEmpty }) {
            return false
        }
        stacks.forEach { (slot, stack) ->
            items[slot] = stack.copy().apply { count = 1 }
            rotations[slot] = 0
        }
        update()
        return true
    }

    internal fun rotateItem(slot: Int): Boolean {
        if (!isSlotActive(slot) || items[slot].isEmpty) {
            return false
        }
        rotations[slot] = ((rotations[slot] + 1) and 7).toByte()
        update()
        return true
    }

    internal fun dropItem(slot: Int): Boolean {
        val world = world ?: return false
        if (!isSlotActive(slot) || items[slot].isEmpty) {
            return false
        }
        drop(world, slot, slotFacing(slot))
        update()
        return true
    }

    internal fun removeItem(slot: Int): Boolean {
        if (!isSlotActive(slot) || items[slot].isEmpty) {
            return false
        }
        clearSlot(slot)
        update()
        return true
    }

    /**
     * 拆除方块时掉落全部物品（包括转角变化后被挡住的格子，避免物品丢失）。
     * breakBlock 时世界里已经是新方块，所以由方块传入原来的状态。
     */
    internal fun dropAllItems(state: IBlockState) {
        val world = world ?: return
        for (slot in items.indices) {
            if (hasItem(slot)) {
                drop(world, slot, storedFacing(state, slot))
            }
        }
        markDirty()
    }

    /** 该格物品所在展示面的朝向，只依赖方块状态和自身记录，不读取世界 */
    protected abstract fun storedFacing(state: IBlockState, slot: Int): EnumFacing

    private fun clearSlot(slot: Int) {
        items[slot] = ItemStack.EMPTY
        rotations[slot] = 0
    }

    /** 物品掉在展示面正前方那一格的中间（与上游 Block.popResource 相同的位置）并清空该格 */
    protected fun drop(world: World, slot: Int, facing: EnumFacing) {
        val front: BlockPos = pos.offset(facing)
        fun spread(): Double = 0.25 + world.rand.nextFloat() * 0.5
        world.spawnEntity(
            EntityItem(world, front.x + spread(), front.y + spread() - 0.125, front.z + spread(), items[slot]).apply { setDefaultPickupDelay() },
        )
        clearSlot(slot)
    }

    /** 左右镜像每一面的展示格：列翻转，旋转方向相反 */
    protected fun mirrorColumns() {
        val savedItems = items.copyOf()
        val savedRotations = rotations.copyOf()
        for (slot in items.indices) {
            val column = slot % GRID_SIZE
            val mirrored = slot - column + GRID_SIZE - 1 - column
            items[mirrored] = savedItems[slot]
            rotations[mirrored] = (-savedRotations[slot] and 7).toByte()
        }
    }

    protected fun hasItem(slot: Int): Boolean = !items[slot].isEmpty

    protected fun update() {
        markDirty()
        val world = world ?: return
        val state: IBlockState = world.getBlockState(pos)
        world.notifyBlockUpdate(pos, state, state, 3)
    }

    override fun readFromNBT(compound: NBTTagCompound) {
        super.readFromNBT(compound)
        items.fill(ItemStack.EMPTY)
        rotations.fill(0)
        val list = compound.getTagList(ITEMS_TAG, Constants.NBT.TAG_COMPOUND)
        for (i in 0 until list.tagCount()) {
            val entry = list.getCompoundTagAt(i)
            val slot = entry.getByte(SLOT_TAG).toInt() and 255
            if (slot in 0 until slotCount && entry.hasKey(ITEM_TAG, Constants.NBT.TAG_COMPOUND)) {
                items[slot] = ItemStack(entry.getCompoundTag(ITEM_TAG))
            }
        }
        if (compound.hasKey(ROTATIONS_TAG, Constants.NBT.TAG_BYTE_ARRAY)) {
            val saved = compound.getByteArray(ROTATIONS_TAG)
            System.arraycopy(saved, 0, rotations, 0, minOf(saved.size, rotations.size))
        }
    }

    override fun writeToNBT(compound: NBTTagCompound): NBTTagCompound {
        val tag = super.writeToNBT(compound)
        val list = NBTTagList()
        items.forEachIndexed { slot, stack ->
            if (!stack.isEmpty) {
                list.appendTag(NBTTagCompound().apply {
                    setByte(SLOT_TAG, slot.toByte())
                    setTag(ITEM_TAG, stack.writeToNBT(NBTTagCompound()))
                })
            }
        }
        tag.setTag(ITEMS_TAG, list)
        tag.setByteArray(ROTATIONS_TAG, rotations.copyOf())
        return tag
    }

    // 朝向/锁定等元数据变化时保留 TileEntity，只有换成别的方块才重建
    override fun shouldRefresh(world: World, pos: BlockPos, oldState: IBlockState, newSate: IBlockState): Boolean =
        oldState.block !== newSate.block

    override fun getUpdateTag(): NBTTagCompound = writeToNBT(NBTTagCompound())

    override fun getUpdatePacket(): SPacketUpdateTileEntity = SPacketUpdateTileEntity(pos, 0, updateTag)

    override fun onDataPacket(net: NetworkManager, pkt: SPacketUpdateTileEntity) {
        readFromNBT(pkt.nbtCompound)
    }

    override fun getRenderBoundingBox(): AxisAlignedBB = AxisAlignedBB(pos.add(-2, -2, -2), pos.add(3, 3, 3))

    internal companion object {
        internal const val GRID_SIZE: Int = 4
        internal const val SLOTS_PER_FACE: Int = GRID_SIZE * GRID_SIZE
        private const val ITEMS_TAG: String = "Items"
        private const val SLOT_TAG: String = "Slot"
        private const val ITEM_TAG: String = "Item"
        private const val ROTATIONS_TAG: String = "Rotations"
    }
}

/** 枪械展示柜（上游 GunDisplayCaseBlockEntity）：一个展示面，物品满亮度显示。 */
internal class GunDisplayCaseTileEntity : DisplayGridTileEntity(SLOTS_PER_FACE) {
    override fun slotFacing(slot: Int): EnumFacing {
        val state = world?.getBlockState(pos)
        return if (state != null && state.block is LegacyGunDisplayCaseBlock) state.getValue(LegacyGunDisplayCaseBlock.FACING) else EnumFacing.NORTH
    }

    override fun storedFacing(state: IBlockState, slot: Int): EnumFacing = state.getValue(LegacyGunDisplayCaseBlock.FACING)

    override val isDisplayGlowing: Boolean get() = true

    /** 与相邻展示柜的连接（按绝对方向 EnumFacing.index 的位掩码）。只有放置时选择连接的方向才会拼成一体 */
    private var connections: Int = 0

    internal fun isConnected(direction: EnumFacing): Boolean = connections and (1 shl direction.index) != 0

    internal fun setConnected(direction: EnumFacing, connected: Boolean) {
        val updated = if (connected) connections or (1 shl direction.index) else connections and (1 shl direction.index).inv()
        if (updated != connections) {
            connections = updated
            update()
        }
    }

    override fun readFromNBT(compound: NBTTagCompound) {
        super.readFromNBT(compound)
        // 没有记录连接的旧存档：保持原来“相邻即相连”的表现
        connections = if (compound.hasKey(CONNECTIONS_TAG, Constants.NBT.TAG_INT)) compound.getInteger(CONNECTIONS_TAG) else ALL_CONNECTIONS
        world?.takeIf { it.isRemote }?.markBlockRangeForRenderUpdate(pos, pos)
    }

    override fun writeToNBT(compound: NBTTagCompound): NBTTagCompound {
        val tag = super.writeToNBT(compound)
        tag.setInteger(CONNECTIONS_TAG, connections)
        return tag
    }

    private companion object {
        const val CONNECTIONS_TAG: String = "Connections"
        const val ALL_CONNECTIONS: Int = 0x3F
    }
}

/** 洞洞板（上游 GunPegboardBlockEntity）：转角时有第二个展示面，发光洞洞板的物品满亮度显示。 */
internal class GunPegboardTileEntity : DisplayGridTileEntity(SLOTS_PER_FACE * 2) {
    private fun actualState(): IBlockState? {
        val world = world ?: return null
        val state = world.getBlockState(pos)
        return if (state.block is LegacyGunPegboardBlock) state.getActualState(world, pos) else null
    }

    override fun isSlotActive(slot: Int): Boolean {
        val state = actualState() ?: return false
        return LegacyGunPegboardBlock.isSlotActive(state, slot)
    }

    override fun slotFacing(slot: Int): EnumFacing {
        val state = actualState() ?: return EnumFacing.NORTH
        return LegacyGunPegboardBlock.slotFacing(state, slot)
    }

    /** 转角形状要看周围的方块：没有物品时不读取，有物品时也只读取一次 */
    override fun forEachVisibleItem(action: (slot: Int, stack: ItemStack, facing: EnumFacing) -> Unit) {
        if (items.all(ItemStack::isEmpty)) {
            return
        }
        val state = actualState() ?: return
        for (slot in items.indices) {
            if (hasItem(slot) && LegacyGunPegboardBlock.isSlotActive(state, slot)) {
                action(slot, items[slot], LegacyGunPegboardBlock.slotFacing(state, slot))
            }
        }
    }

    override val isDisplayGlowing: Boolean
        get() = (world?.getBlockState(pos)?.block as? LegacyGunPegboardBlock)?.glowing == true

    /** 展示格按哪种转角形状存放；null 表示还没放过物品，或是没有记录的旧存档 */
    private var slotShape: PegboardShape? = null

    override fun setItem(slot: Int, stack: ItemStack): Boolean {
        rememberShape()
        return super.setItem(slot, stack)
    }

    override fun setItems(stacks: Map<Int, ItemStack>): Boolean {
        rememberShape()
        return super.setItems(stacks)
    }

    private fun rememberShape() {
        if (slotShape == null) {
            slotShape = actualState()?.getValue(LegacyGunPegboardBlock.SHAPE)
        }
    }

    override fun storedFacing(state: IBlockState, slot: Int): EnumFacing {
        val facing = state.getValue(LegacyGunPegboardBlock.FACING)
        return if (slot < SLOTS_PER_FACE) facing else slotShape?.cornerFacing(facing) ?: facing
    }

    /** 形状变化时，被挡住的格子和重新折叠的那一面上的物品掉落 */
    internal fun updateShape(state: IBlockState) {
        val shape = state.getValue(LegacyGunPegboardBlock.SHAPE)
        val previous = slotShape
        if (previous == shape) {
            return
        }
        slotShape = shape
        val world = world ?: return
        val facing = state.getValue(LegacyGunPegboardBlock.FACING)
        var dropped = false
        for (slot in 0 until slotCount) {
            val secondFace = slot >= SLOTS_PER_FACE
            if (hasItem(slot) && (!LegacyGunPegboardBlock.isSlotActive(state, slot) || (secondFace && previous != null))) {
                drop(world, slot, if (secondFace) (previous ?: shape).cornerFacing(facing) else facing)
                dropped = true
            }
        }
        if (dropped) update() else markDirty()
    }

    /** 结构方块镜像放置：左右转角互换时，每一面的展示格也要镜像 */
    override fun mirror(mirrorIn: Mirror) {
        val shape = slotShape
        if (mirrorIn == Mirror.NONE || shape == null || shape == PegboardShape.STRAIGHT) {
            return
        }
        slotShape = if (shape == PegboardShape.CORNER_LEFT) PegboardShape.CORNER_RIGHT else PegboardShape.CORNER_LEFT
        mirrorColumns()
    }

    /** 染色颜色（RGB），-1 表示未染色 */
    internal var color: Int = -1
        private set

    /** 颜色是放置时从相邻洞洞板继承的：拆下时不给掉落物染色 */
    internal var inheritedColor: Boolean = false
        private set

    internal fun setColor(color: Int, inherited: Boolean) {
        val normalized = if (color < 0) -1 else color and 0xFFFFFF
        val inheritedNow = normalized >= 0 && inherited
        if (this.color == normalized && inheritedColor == inheritedNow) {
            return
        }
        this.color = normalized
        inheritedColor = inheritedNow
        update()
    }

    override fun readFromNBT(compound: NBTTagCompound) {
        super.readFromNBT(compound)
        color = if (compound.hasKey(COLOR_TAG, Constants.NBT.TAG_INT)) compound.getInteger(COLOR_TAG) and 0xFFFFFF else -1
        inheritedColor = color >= 0 && compound.getBoolean(INHERITED_COLOR_TAG)
        slotShape = compound.getString(SLOT_SHAPE_TAG).let { name -> PegboardShape.values().firstOrNull { it.getName() == name } }
        // 颜色改变后客户端需要重建区块网格才能刷新方块染色
        world?.takeIf { it.isRemote }?.markBlockRangeForRenderUpdate(pos, pos)
    }

    override fun writeToNBT(compound: NBTTagCompound): NBTTagCompound {
        val tag = super.writeToNBT(compound)
        if (color >= 0) tag.setInteger(COLOR_TAG, color)
        if (inheritedColor) tag.setBoolean(INHERITED_COLOR_TAG, true)
        slotShape?.let { tag.setString(SLOT_SHAPE_TAG, it.getName()) }
        return tag
    }

    private companion object {
        const val COLOR_TAG: String = "Color"
        const val INHERITED_COLOR_TAG: String = "InheritedColor"
        const val SLOT_SHAPE_TAG: String = "SlotShape"
    }
}
