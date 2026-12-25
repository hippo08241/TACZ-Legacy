package com.tacz.legacy.common.item

import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.init.Bootstrap
import net.minecraft.inventory.InventoryBasic
import net.minecraft.inventory.Slot
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AmmoBoxInventoryInteractionsTest {
    companion object {
        private lateinit var gameDir: File

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gameDir = Files.createTempDirectory("tacz-ammo-box").toFile()
            TACZGunPackRuntimeRegistry.clearForTests()
            DefaultGunPackExporter.exportIfNeeded(gameDir)
        }

        @JvmStatic
        @AfterClass
        fun tearDown() {
            TACZGunPackRuntimeRegistry.clearForTests()
            gameDir.deleteRecursively()
        }
    }

    private fun ammo(count: Int): ItemStack = ItemStack(LegacyItems.AMMO, count).apply {
        LegacyItems.AMMO.setAmmoId(this, ResourceLocation("tacz", "556x45"))
    }

    @Test
    fun `withdrawn ammo respects slot validity and slot stack limit`() {
        val inventory = InventoryBasic("test", false, 3)
        val normal = Slot(inventory, 0, 0, 0)
        val outputLike = object : Slot(inventory, 1, 0, 0) {
            override fun isItemValid(stack: ItemStack): Boolean = false
        }
        val singleItem = object : Slot(inventory, 2, 0, 0) {
            override fun getSlotStackLimit(): Int = 1
        }
        val stack = ammo(60)
        val stackLimit = stack.maxStackSize
        assertEquals(minOf(60, stackLimit), AmmoBoxInventoryInteractions.insertableCount(normal, stack))
        assertEquals(0, AmmoBoxInventoryInteractions.insertableCount(outputLike, stack))
        assertEquals(1, AmmoBoxInventoryInteractions.insertableCount(singleItem, stack))
        assertEquals(0, AmmoBoxInventoryInteractions.insertableCount(normal, ItemStack.EMPTY))
    }
}
