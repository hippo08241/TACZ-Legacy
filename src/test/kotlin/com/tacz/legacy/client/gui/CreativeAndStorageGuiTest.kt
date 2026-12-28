package com.tacz.legacy.client.gui

import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.TACZPackInfo
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.BeforeClass
import org.junit.Test

class CreativeAndStorageGuiTest {
    private fun ammo(id: String) = ItemStack(LegacyItems.AMMO).also { LegacyItems.AMMO.setAmmoId(it, ResourceLocation(id)) }

    @Test
    fun `items are grouped by the pack of their content with the default pack first`() {
        val box = ItemStack(LegacyItems.AMMO_BOX).also { LegacyItems.AMMO_BOX.setAmmoId(it, ResourceLocation("beta", "round")) }
        val items = listOf(ammo("beta:a"), ammo("alpha:a"), ammo("tacz:9mm"), ammo("beta:b"), box, ItemStack(Items.APPLE), ItemStack.EMPTY)
        val groups = CreativePackSidebar.groupByPack(items)
        assertEquals(listOf("tacz", "beta", "alpha", "minecraft"), groups.keys.toList())
        assertEquals(listOf(items[0], items[3], items[4]), groups["beta"])
    }

    @Test
    fun `pack logo resolves relative to its own namespace`() {
        assertEquals(ResourceLocation("tacz", "textures/pack.png"), TACZPackInfo(logo = "tacz:textures/pack.png").logoTexture("demo"))
        assertEquals(ResourceLocation("demo", "textures/gui/logo.png"), TACZPackInfo(logo = "textures/gui/logo.png").logoTexture("demo"))
        assertNull(TACZPackInfo().logoTexture("demo"))
        assertNull(TACZPackInfo(logo = " ").logoTexture("demo"))
    }

    @Test
    fun `ammo counts use compact labels`() {
        assertEquals("999", AmmoCountFormat.format(999))
        assertEquals("1k", AmmoCountFormat.format(1_000))
        assertEquals("1.2k", AmmoCountFormat.format(1_299))
        assertEquals("12k", AmmoCountFormat.format(12_900))
        assertEquals("3.4m", AmmoCountFormat.format(3_450_000))
        assertEquals("2b", AmmoCountFormat.format(2_050_000_000))
    }

    companion object {
        @JvmStatic
        @BeforeClass
        fun bootstrap() {
            Bootstrap.register()
        }
    }
}
