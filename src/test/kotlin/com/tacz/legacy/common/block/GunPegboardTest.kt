package com.tacz.legacy.common.block

import com.tacz.legacy.common.block.entity.GunPegboardTileEntity
import com.tacz.legacy.common.block.entity.LegacyBlockEntities
import com.tacz.legacy.common.config.GunPegboardItemConfigRead
import com.tacz.legacy.common.item.LegacyItems
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagList
import net.minecraft.util.Mirror
import net.minecraftforge.common.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class GunPegboardTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            LegacyBlockEntities.registerAll()
        }
    }

    @After
    fun resetConfig() = GunPegboardItemConfigRead.reload(emptyList(), emptyList())

    private fun pegboard(shape: PegboardShape?, slot: Int, rotation: Int) = GunPegboardTileEntity().apply {
        readFromNBT(NBTTagCompound().apply {
            setTag("Items", NBTTagList().apply {
                appendTag(NBTTagCompound().apply {
                    setByte("Slot", slot.toByte())
                    setTag("Item", ItemStack(Items.IRON_SWORD).writeToNBT(NBTTagCompound()))
                })
            })
            setByteArray("Rotations", ByteArray(32).also { it[slot] = rotation.toByte() })
            shape?.let { setString("SlotShape", it.getName()) }
        })
    }

    private fun GunPegboardTileEntity.savedSlot(): Pair<Int, Int> {
        val tag = writeToNBT(NBTTagCompound())
        val slot = tag.getTagList("Items", Constants.NBT.TAG_COMPOUND).getCompoundTagAt(0).getByte("Slot").toInt()
        return slot to tag.getByteArray("Rotations")[slot].toInt()
    }

    @Test
    fun `mirrored structures swap the columns of corner boards`() {
        val corner = pegboard(PegboardShape.CORNER_LEFT, slot = 17, rotation = 1).apply { mirror(Mirror.LEFT_RIGHT) }
        assertEquals(18 to 7, corner.savedSlot())
        assertEquals("corner_right", corner.writeToNBT(NBTTagCompound()).getString("SlotShape"))
        assertEquals(17 to 1, pegboard(PegboardShape.CORNER_LEFT, 17, 1).apply { mirror(Mirror.NONE) }.savedSlot())
        assertEquals(1 to 2, pegboard(PegboardShape.STRAIGHT, 1, 2).apply { mirror(Mirror.LEFT_RIGHT) }.savedSlot())
        assertEquals(1 to 2, pegboard(null, 1, 2).apply { mirror(Mirror.LEFT_RIGHT) }.savedSlot())
    }

    @Test
    fun `config lists decide what can be displayed`() {
        val gun = ItemStack(LegacyItems.MODERN_KINETIC_GUN)
        val sword = ItemStack(Items.IRON_SWORD)
        assertTrue(GunPegboardItemConfigRead.canPlace(gun))
        assertFalse(GunPegboardItemConfigRead.canPlace(sword))
        assertFalse(GunPegboardItemConfigRead.canPlace(ItemStack.EMPTY))
        GunPegboardItemConfigRead.reload(listOf(" minecraft:iron_sword ", ""), emptyList())
        assertTrue(GunPegboardItemConfigRead.canPlace(sword))
        GunPegboardItemConfigRead.reload(listOf("minecraft:iron_sword"), listOf("minecraft:iron_sword"))
        assertFalse(GunPegboardItemConfigRead.canPlace(sword))
    }
}
