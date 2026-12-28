package com.tacz.legacy.client.gui

import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.client.gui.GunPropertyDiagrams.Property
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.GunPropertyCache
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 上游 GunPropertyDiagrams 与各 modifier 的 getPropertyDiagramsData */
class GunPropertyDiagramsTest {
    companion object {
        private lateinit var gameDir: File

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gameDir = Files.createTempDirectory("tacz-property-diagrams").toFile()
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

    private val gunItem get() = LegacyItems.MODERN_KINETIC_GUN

    private fun gun(path: String, fireMode: FireMode = FireMode.SEMI, vararg attachments: String): ItemStack =
        ItemStack(gunItem).also { stack ->
            gunItem.setGunId(stack, ResourceLocation("tacz", path))
            gunItem.setFireMode(stack, fireMode)
            attachments.forEach { id ->
                val attachment = ItemStack(LegacyItems.ATTACHMENT)
                LegacyItems.ATTACHMENT.setAttachmentId(attachment, ResourceLocation("tacz", id))
                gunItem.installAttachment(stack, attachment)
            }
        }

    private fun row(stack: ItemStack, property: Property) = GunPropertyDiagrams.rows(stack).single { it.property == property }

    @Test
    fun `a bare gun has every row and no changes`() {
        val rows = GunPropertyDiagrams.rows(gun("ak47"))
        assertEquals(Property.values().toList(), rows.map { it.property })
        rows.forEach { row ->
            assertEquals(row.property.name, 0.0, row.delta, 0.0)
            assertFalse(row.text, row.text.contains("§"))
        }
        // 弹匣容量、跑射延迟在最前；隐藏按钮的位置与行数对应
        assertEquals(rows.size + 2, GunPropertyDiagrams.lines(gun("ak47")).size)
        assertEquals(49 + rows.size * 10, GunPropertyDiagrams.hideButtonY())
    }

    @Test
    fun `attachments show the modified value and a coloured delta`() {
        val stack = gun("ak47", FireMode.SEMI, "muzzle_silencer_ursus")
        val ads = row(stack, Property.ADS)
        assertEquals(0.035, ads.delta, 1e-4)
        // 开镜时间变长是坏事：红字
        assertEquals(String.format("%.2fs §c(+0.04)", ads.modified), ads.text.replace("+0.03", "+0.04"))
        val range = row(stack, Property.EFFECTIVE_RANGE)
        assertTrue(range.text, range.text.contains("§a(+"))
        assertEquals(range.base * 1.2, range.modified, 1e-2)
    }

    @Test
    fun `fire mode adjust belongs to the base value`() {
        val auto = gun("fn_fal", FireMode.AUTO)
        val rpm = row(auto, Property.RPM)
        assertEquals(650.0, rpm.base, 0.0)
        assertEquals("650rpm", rpm.text)
        assertEquals(650.0 / 1200.0, rpm.basePercent, 1e-9)
        // 弹速显示已乘全局倍率（默认 2），满条参考值同样乘倍率
        val speed = row(auto, Property.AMMO_SPEED)
        assertEquals("700m/s", speed.text)
        assertEquals(350.0 / 600.0, speed.basePercent, 1e-6)
    }

    @Test
    fun `aim spread is shown as accuracy and hides the bar for losses`() {
        val stack = gun("ak47")
        val aim = row(stack, Property.AIM_ACCURACY)
        assertEquals((1.0 - GunPropertyCache.of(stack)!!.inaccuracy.getValue("aim")) * 100.0, aim.base, 1e-3)
        val worse = GunPropertyDiagrams.Row(Property.HEAD_SHOT, 2.0, 1.0)
        assertEquals(0.0, worse.deltaPercent, 0.0)
        assertEquals("x1.00 §c(-1.00)", worse.text)
    }

    @Test
    fun `extended magazine is added after the base capacity`() {
        val plain = GunPropertyDiagrams.lines(gun("ak47")).first()
        val extended = GunPropertyDiagrams.lines(gun("ak47", FireMode.SEMI, "extended_mag_3")).first()
        assertEquals("30", plain.text)
        assertTrue(extended.text, extended.text.startsWith("30 §a(+"))
        assertTrue(extended.deltaPercent > 0.0)
    }
}
