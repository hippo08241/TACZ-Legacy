package com.tacz.legacy.common.block

import com.tacz.legacy.common.block.entity.LegacyBlockEntities
import com.tacz.legacy.common.block.entity.StatueTileEntity
import com.tacz.legacy.common.block.entity.TargetTileEntity
import net.minecraft.block.BlockDoor.EnumDoorHalf
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.Vec3d
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class TallBlockTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            LegacyBlockEntities.registerAll()
        }
    }

    @Test
    fun `every state survives the metadata round trip`() {
        for (block in listOf(LegacyBlocks.TARGET, LegacyBlocks.STATUE)) {
            val states = block.blockState.validStates
            assertEquals(states.size, states.map(block::getMetaFromState).toSet().size)
            states.forEach { assertEquals(it, block.getStateFromMeta(block.getMetaFromState(it))) }
        }
        // 旧存档里只有一格、元数据为 0 的标靶读成立着的下半格
        val old = LegacyBlocks.TARGET.getStateFromMeta(0)
        assertEquals(EnumDoorHalf.LOWER, old.getValue(LegacyTallBlock.HALF))
        assertTrue(old.getValue(LegacyTargetBlock.STAND))
        assertTrue(LegacyBlocks.TARGET.hasTileEntity(old))
        assertFalse(LegacyBlocks.TARGET.hasTileEntity(old.withProperty(LegacyTallBlock.HALF, EnumDoorHalf.UPPER)))
    }

    @Test
    fun `redstone strength falls off from the bullseye`() {
        fun strength(x: Double, y: Double, upper: Boolean = true) = LegacyTargetBlock.redstoneStrength(Vec3d(x, y, 10.6), EnumFacing.Axis.Z, upper)
        assertEquals(15, strength(-3.5, 65.32))
        assertEquals(8, strength(-3.375, 65.32))
        assertEquals(1, strength(-3.2, 65.32))
        assertEquals(1, strength(-3.5, 65.95))
        assertEquals(1, strength(-3.5, 64.32, upper = false))
        // 侧面朝 X 的标靶看 z 方向的偏移
        assertEquals(15, LegacyTargetBlock.redstoneStrength(Vec3d(3.375, 65.32, 7.5), EnumFacing.Axis.X, true))
    }

    @Test
    fun `statue reads guns stored by older versions`() {
        val old = NBTTagCompound().apply { setTag("StoredItem", ItemStack(Items.IRON_SWORD).writeToNBT(NBTTagCompound())) }
        val statue = StatueTileEntity().apply { readFromNBT(old) }
        assertEquals(Items.IRON_SWORD, statue.gun.item)
        val saved = statue.writeToNBT(NBTTagCompound())
        assertFalse(saved.hasKey("StoredItem"))
        assertEquals(Items.IRON_SWORD, StatueTileEntity().apply { readFromNBT(saved) }.gun.item)
        assertTrue(StatueTileEntity().apply { readFromNBT(NBTTagCompound()) }.gun.isEmpty)
    }

    @Test
    fun `target keeps its name and signal`() {
        val tag = NBTTagCompound().apply { setString("CustomName", "Steve"); setInteger("Power", 9) }
        val target = TargetTileEntity().apply { readFromNBT(tag) }
        assertEquals("Steve", target.customName)
        assertEquals(9, target.power)
    }
}
