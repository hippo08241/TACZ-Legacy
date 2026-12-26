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

    @Test
    fun `full ammo box keeps the slot untouched but still consumes the click`() {
        val inventory = InventoryBasic("test", false, 1)
        val slot = Slot(inventory, 0, 0, 0)
        val box = ItemStack(LegacyItems.AMMO_BOX)
        val stackSize = TACZGunPackRuntimeRegistry.getSnapshot().ammos.getValue(ResourceLocation("tacz", "556x45")).stackSize
        val capacity = stackSize * com.tacz.legacy.common.config.LegacyConfigManager.server.ammoBoxStackSize
        LegacyItems.AMMO_BOX.setAmmoId(box, ResourceLocation("tacz", "556x45"))
        LegacyItems.AMMO_BOX.setAmmoCount(box, capacity - 5)

        inventory.setInventorySlotContents(0, ammo(20))
        assertEquals(
            AmmoBoxInventoryInteractions.DepositResult.INSERTED,
            AmmoBoxInventoryInteractions.depositIntoBox(box, LegacyItems.AMMO_BOX, slot, slot.stack),
        )
        assertEquals(15, slot.stack.count)
        assertEquals(capacity, LegacyItems.AMMO_BOX.getAmmoCount(box))

        // 已满：上游不取弹药，也不让原版把弹药盒和弹药互换
        assertEquals(
            AmmoBoxInventoryInteractions.DepositResult.BOX_FULL,
            AmmoBoxInventoryInteractions.depositIntoBox(box, LegacyItems.AMMO_BOX, slot, slot.stack),
        )
        assertEquals(15, slot.stack.count)
        assertEquals(capacity, LegacyItems.AMMO_BOX.getAmmoCount(box))

        // 类型不同：交给原版处理
        inventory.setInventorySlotContents(0, ItemStack(LegacyItems.AMMO, 10).apply { LegacyItems.AMMO.setAmmoId(this, ResourceLocation("tacz", "9mm")) })
        assertEquals(
            AmmoBoxInventoryInteractions.DepositResult.NOT_HANDLED,
            AmmoBoxInventoryInteractions.depositIntoBox(box, LegacyItems.AMMO_BOX, slot, slot.stack),
        )
    }
}
