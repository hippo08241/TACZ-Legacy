package com.tacz.legacy.common.crafting

import net.minecraft.init.Blocks
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.item.ItemStack
import net.minecraftforge.oredict.OreDictionary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class ModernTagIngredientTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    @Test
    fun `uses the substitute until a mod registers the ore`() {
        // 只在这个测试里用的矿物词典名，不影响别的测试
        val ingredient = ModernTagIngredient("ingotCopperForTest", "forge:ingots/copper")
        assertTrue(ingredient.apply(ItemStack(Blocks.REDSTONE_BLOCK)))
        assertFalse(ingredient.apply(ItemStack(Items.GOLD_INGOT)))
        assertEquals(1, ingredient.getMatchingStacks().size)
        assertEquals(1, ingredient.validItemStacksPacked.size)
        OreDictionary.registerOre("ingotCopperForTest", Items.GOLD_INGOT)
        assertTrue(ingredient.apply(ItemStack(Items.GOLD_INGOT)))
        assertFalse(ingredient.apply(ItemStack(Blocks.REDSTONE_BLOCK)))
        assertEquals(Items.GOLD_INGOT, ingredient.getMatchingStacks().single().item)
    }
}
