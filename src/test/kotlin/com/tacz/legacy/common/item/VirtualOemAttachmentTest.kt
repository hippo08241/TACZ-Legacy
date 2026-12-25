package com.tacz.legacy.common.item

import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.creativetab.CreativeTabs
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.NonNullList
import net.minecraft.util.ResourceLocation
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 原厂（OEM）配件：默认装上、可选列表、标记（上游 1.2.0 VirtualOemAttachment / DefaultGunAttachments）。 */
class VirtualOemAttachmentTest {
    companion object {
        private lateinit var gameDir: File
        private val AK47 = ResourceLocation("tacz", "ak47")
        private val OEM_TACTICAL = ResourceLocation("tacz", "oem_stock_tactical")
        private val OEM_LIGHT = ResourceLocation("tacz", "oem_stock_light")
        private val OEM_HEAVY = ResourceLocation("tacz", "oem_stock_heavy")

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gameDir = Files.createTempDirectory("tacz-virtual-oem").toFile()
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

    private fun newGun(gunId: ResourceLocation): ItemStack = ItemStack(LegacyItems.MODERN_KINETIC_GUN).apply {
        LegacyItems.MODERN_KINETIC_GUN.setGunId(this, gunId)
    }

    @Test
    fun `ak47 lists its oem stocks and defaults to the tactical one`() {
        assertEquals(mapOf(AttachmentType.STOCK to OEM_TACTICAL), VirtualOemAttachment.defaults(AK47))
        listOf(OEM_TACTICAL, OEM_LIGHT, OEM_HEAVY).forEach { id ->
            assertTrue(id.toString(), VirtualOemAttachment.isAllowedVirtualOem(AK47, id, AttachmentType.STOCK))
            assertTrue(id.toString(), VirtualOemAttachment.isBuiltinAttachment(id))
        }
        assertFalse(VirtualOemAttachment.isAllowedVirtualOem(AK47, OEM_HEAVY, AttachmentType.SCOPE))
        assertFalse(VirtualOemAttachment.isBuiltinAttachment(ResourceLocation("tacz", "scope_acog_ta31")))
    }

    @Test
    fun `installing defaults puts a marked oem stock on a new gun`() {
        val gun = newGun(AK47)
        VirtualOemAttachment.installDefaults(gun)
        val stock = LegacyItems.MODERN_KINETIC_GUN.getAttachment(gun, AttachmentType.STOCK)
        assertEquals(OEM_TACTICAL, LegacyItems.ATTACHMENT.getAttachmentId(stock))
        assertTrue(VirtualOemAttachment.isMarked(stock))

        // 已有配件的槽位不覆盖
        val custom = newGun(AK47)
        val heavy = ItemStack(LegacyItems.ATTACHMENT).apply { LegacyItems.ATTACHMENT.setAttachmentId(this, OEM_HEAVY) }
        LegacyItems.MODERN_KINETIC_GUN.installAttachment(custom, heavy)
        VirtualOemAttachment.installDefaults(custom)
        val kept = LegacyItems.MODERN_KINETIC_GUN.getAttachment(custom, AttachmentType.STOCK)
        assertEquals(OEM_HEAVY, LegacyItems.ATTACHMENT.getAttachmentId(kept))
        assertFalse(VirtualOemAttachment.isMarked(kept))
    }

    @Test
    fun `creative tab and gun smith results come with default oem attachments`() {
        val items = NonNullList.create<ItemStack>()
        LegacyItems.MODERN_KINETIC_GUN.getSubItems(CreativeTabs.SEARCH, items)
        val creativeAk = items.first { LegacyItems.MODERN_KINETIC_GUN.getGunId(it) == AK47 }
        assertEquals(OEM_TACTICAL, LegacyItems.MODERN_KINETIC_GUN.getAttachmentId(creativeAk, AttachmentType.STOCK))

        val craftedAk = LegacyGunSmithingRuntime.recipes().values
            .map { it.result }
            .first { it.item == LegacyItems.MODERN_KINETIC_GUN && LegacyItems.MODERN_KINETIC_GUN.getGunId(it) == AK47 }
        val craftedStock = LegacyItems.MODERN_KINETIC_GUN.getAttachment(craftedAk, AttachmentType.STOCK)
        assertEquals(OEM_TACTICAL, LegacyItems.ATTACHMENT.getAttachmentId(craftedStock))
        assertTrue(VirtualOemAttachment.isMarked(craftedStock))
    }

    @Test
    fun `refit candidates offer the other oem stocks but not the installed or inventory ones`() {
        val gun = newGun(AK47)
        VirtualOemAttachment.installDefaults(gun)
        val offered = LegacyGunRefitRuntime.virtualOemAttachments(gun, AttachmentType.STOCK)
            .map { LegacyItems.ATTACHMENT.getAttachmentId(it) }
        assertTrue(OEM_LIGHT in offered)
        assertTrue(OEM_HEAVY in offered)
        assertFalse(OEM_TACTICAL in offered)
        offered.forEach { id -> assertTrue(id.toString(), VirtualOemAttachment.isAllowedVirtualOem(AK47, id, AttachmentType.STOCK)) }

        val withoutHeavy = LegacyGunRefitRuntime.virtualOemAttachments(gun, AttachmentType.STOCK, setOf(OEM_HEAVY))
            .map { LegacyItems.ATTACHMENT.getAttachmentId(it) }
        assertFalse(OEM_HEAVY in withoutHeavy)
        assertTrue(LegacyGunRefitRuntime.virtualOemAttachments(gun, AttachmentType.SCOPE).isEmpty())
    }
}
