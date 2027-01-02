package com.tacz.legacy.common.crafting

import com.tacz.legacy.common.item.AmmoBoxItem
import com.tacz.legacy.common.item.GunPegboardItem
import com.tacz.legacy.common.item.LegacyItems
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.init.Blocks
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.inventory.Container
import net.minecraft.inventory.InventoryCrafting
import net.minecraft.item.EnumDyeColor
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class DyeableItemRecipeTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    private fun grid(vararg stacks: ItemStack) = InventoryCrafting(
        object : Container() {
            override fun canInteractWith(playerIn: EntityPlayer): Boolean = true
            override fun onCraftMatrixChanged(inventoryIn: net.minecraft.inventory.IInventory) = Unit
        },
        3, 3,
    ).also { grid -> stacks.forEachIndexed(grid::setInventorySlotContents) }

    @Test
    fun `ammo boxes keep their contents when dyed`() {
        val box = ItemStack(LegacyItems.AMMO_BOX)
        LegacyItems.AMMO_BOX.setAmmoId(box, ResourceLocation("tacz", "9mm"))
        LegacyItems.AMMO_BOX.setAmmoCount(box, 40)
        // 上游没有染色时的默认颜色
        assertEquals(0x727D6B, AmmoBoxItem.getTintColor(box))

        val red = ItemStack(Items.DYE, 1, EnumDyeColor.RED.dyeDamage)
        val dyed = DyeableItemRecipe().getCraftingResult(grid(box, red))
        assertTrue(GunPegboardItem.hasColor(dyed))
        assertEquals(GunPegboardItem.getColor(dyed), AmmoBoxItem.getTintColor(dyed))
        assertEquals(40, LegacyItems.AMMO_BOX.getAmmoCount(dyed))
        assertTrue(DyeableItemRecipe().getCraftingResult(grid(box, box, red)).isEmpty)
    }

    /** Thermal Expansion은 시작 중에 월드 없이 원목마다 맞는 제작법을 찾는다 */
    @Test
    fun `recipes can be queried without a world`() {
        val red = ItemStack(Items.DYE, 1, EnumDyeColor.RED.dyeDamage)
        assertTrue(DyeableItemRecipe().matches(grid(ItemStack(LegacyItems.AMMO_BOX), red), null))
        assertFalse(DyeableItemRecipe().matches(grid(ItemStack(Blocks.LOG)), null))
    }
}
