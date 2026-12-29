package com.tacz.legacy.common.block.entity

import com.mojang.authlib.GameProfile
import com.tacz.legacy.common.block.LegacyTargetBlock
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.foundation.PlayerProfiles
import net.minecraft.block.state.IBlockState
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTUtil
import net.minecraft.network.NetworkManager
import net.minecraft.network.play.server.SPacketUpdateTileEntity
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.ITickable
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.BlockPos
import net.minecraft.world.World
import net.minecraftforge.common.util.Constants

/** 只在客户端使用、随方块一起渲染的 TileEntity 共有部分 */
internal abstract class DisplayTileEntity : TileEntity() {
    protected fun sync() {
        markDirty()
        val world = world ?: return
        val state = world.getBlockState(pos)
        world.notifyBlockUpdate(pos, state, state, 3)
    }

    /** 倒下、立起只改变方块状态，TileEntity 要保留 */
    override fun shouldRefresh(world: World, pos: BlockPos, oldState: IBlockState, newSate: IBlockState): Boolean = oldState.block !== newSate.block

    override fun getUpdateTag(): NBTTagCompound = writeToNBT(NBTTagCompound())

    override fun getUpdatePacket(): SPacketUpdateTileEntity = SPacketUpdateTileEntity(pos, 0, updateTag)

    override fun onDataPacket(net: NetworkManager, pkt: SPacketUpdateTileEntity) = readFromNBT(pkt.nbtCompound)

    override fun getRenderBoundingBox(): AxisAlignedBB = AxisAlignedBB(pos.add(-2, 0, -2), pos.add(2, 2, 2))

    override fun getMaxRenderDistanceSquared(): Double = LegacyConfigManager.client.targetRenderDistance.toDouble().let { it * it }
}

internal class TargetTileEntity : DisplayTileEntity(), ITickable {
    /** 标靶上显示谁的头；用铁砧命名过的标靶才有 */
    internal var owner: GameProfile? = null
        private set
    internal var customName: String? = null
        private set

    /** 红石输出。方块状态放不下 16 级，存在这里 */
    internal var power: Int = 0
        set(value) {
            field = value
            markDirty()
        }

    /** 倒下的角度（0 立起，90 倒平），仅客户端 */
    internal var rotation: Float = 0f
        private set
    internal var lastRotation: Float = 0f
        private set

    override fun update() {
        if (!world.isRemote) {
            return
        }
        val state = world.getBlockState(pos)
        if (state.block !is LegacyTargetBlock) {
            return
        }
        lastRotation = rotation
        rotation = if (state.getValue(LegacyTargetBlock.STAND)) maxOf(rotation - 18f, 0f) else minOf(rotation + 45f, 90f)
    }

    internal fun setNamed(name: String) {
        customName = name
        owner = GameProfile(null, name)
        sync()
        PlayerProfiles.lookupOnServer(name) { resolved ->
            if (!isInvalid && customName == name) {
                owner = resolved
                sync()
            }
        }
    }

    override fun readFromNBT(compound: NBTTagCompound) {
        super.readFromNBT(compound)
        owner = if (compound.hasKey(OWNER_TAG, Constants.NBT.TAG_COMPOUND)) NBTUtil.readGameProfileFromNBT(compound.getCompoundTag(OWNER_TAG)) else null
        customName = compound.getString(CUSTOM_NAME_TAG).takeIf(String::isNotEmpty)
        power = compound.getInteger(POWER_TAG)
    }

    override fun writeToNBT(compound: NBTTagCompound): NBTTagCompound {
        super.writeToNBT(compound)
        owner?.let { compound.setTag(OWNER_TAG, NBTUtil.writeGameProfile(NBTTagCompound(), it)) }
        customName?.let { compound.setString(CUSTOM_NAME_TAG, it) }
        compound.setInteger(POWER_TAG, power)
        return compound
    }

    private companion object {
        const val OWNER_TAG = "Owner"
        const val CUSTOM_NAME_TAG = "CustomName"
        const val POWER_TAG = "Power"
    }
}
