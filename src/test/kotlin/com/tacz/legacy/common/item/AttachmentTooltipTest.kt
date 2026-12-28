package com.tacz.legacy.common.item

import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.TextFormatting
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 配件提示与上游 ClientAttachmentItemTooltip / 各 Modifier.initComponents 一致。 */
class AttachmentTooltipTest {
    companion object {
        private lateinit var gameDir: File

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gameDir = Files.createTempDirectory("tacz-attachment-tooltip").toFile()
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

    @After
    fun resetHooks() {
        LegacyRuntimeTooltipSupport.shiftDown = { false }
    }

    private fun attachment(path: String): ItemStack = ItemStack(LegacyItems.ATTACHMENT).also {
        LegacyItems.ATTACHMENT.setAttachmentId(it, ResourceLocation("tacz", path))
    }

    private fun tooltip(stack: ItemStack): List<String> = mutableListOf<String>().also {
        LegacyRuntimeTooltipSupport.appendAttachmentTooltip(stack, LegacyItems.ATTACHMENT, it)
    }

    private fun plain(line: String): String = TextFormatting.getTextWithoutFormattingCodes(line) ?: line

    @Test
    fun `recoil_push attachments show the aqua recoil propulsion line`() {
        val aqua = TextFormatting.AQUA.toString()
        val overpressure = tooltip(attachment("ammo_mod_overpressure_recoil"))
        assertEquals(1, overpressure.count { it.startsWith(aqua) })
        assertEquals(0, tooltip(attachment("muzzle_silencer_mirage")).count { it.startsWith(aqua) })
    }

    @Test
    fun `scopes list their 1_2_0 features`() {
        // xm157：测距 + 弹着点预测；xl50：测距 + 白热热成像；98k 什么都没有
        fun aquaKeys(path: String) = tooltip(attachment(path)).filter { it.startsWith(TextFormatting.AQUA.toString()) }.map(::plain)
        assertEquals(listOf("+ Rangefinder", "+ Fire Control"), aquaKeys("scope_xm157"))
        assertEquals(listOf("+ Rangefinder", "+ Thermal Imaging"), aquaKeys("scope_xl50"))
        assertEquals(emptyList<String>(), aquaKeys("scope_98k"))
    }

    @Test
    fun `muzzle attachments show flash and smoke changes`() {
        val raw = TACZGunPackRuntimeRegistry.getSnapshot().attachments.getValue(ResourceLocation("tacz", "muzzle_silencer_mirage")).data.raw
        val expected = listOf("flash_hider", "smoke_hider").count { key -> raw.get(key)?.asFloat?.let { it != 1f } == true }
        val lines = tooltip(attachment("muzzle_silencer_mirage")).filter { plain(it) == "flash_hider" || plain(it) == "smoke_hider" }
        assertTrue(expected > 0)
        assertEquals(expected, lines.size)
    }

    @Test
    fun `modifier lines follow upstream baselines colors and hash map order`() {
        val modifiers = TACZGunPackRuntimeRegistry.getSnapshot().attachments.getValue(ResourceLocation("tacz", "muzzle_silencer_mirage")).data.modifiers
        val lines = AttachmentModifierTooltip.lines(modifiers, defaultFireSoundDistance = 64)
        // 上游 HashMap 遍历顺序：ads, effective_range, weight_modifier, inaccuracy, silence, head_shot
        assertEquals(
            listOf(
                AttachmentModifierTooltip.Line(TextFormatting.RED, "tooltip.tacz.attachment.ads.increase"),
                AttachmentModifierTooltip.Line(TextFormatting.RED, "tooltip.tacz.attachment.effective_range.decrease"),
                AttachmentModifierTooltip.Line(TextFormatting.RED, "tooltip.tacz.attachment.weight.increase"),
                // 散布变大：上游文案以精准度为主语，用 decrease 键
                AttachmentModifierTooltip.Line(TextFormatting.RED, "tooltip.tacz.attachment.inaccuracy.decrease"),
                // 距离 64 - 24 = 40 变小：颜色与上游相同（绿色），键改用 decrease
                AttachmentModifierTooltip.Line(TextFormatting.GREEN, "tooltip.tacz.attachment.sound_distance.decrease"),
                AttachmentModifierTooltip.Line(TextFormatting.GREEN, "tooltip.tacz.attachment.silence"),
                AttachmentModifierTooltip.Line(TextFormatting.GREEN, "tooltip.tacz.attachment.head_shot.increase"),
            ),
            lines,
        )
    }

    @Test
    fun `function based modifiers are evaluated in the sandbox`() {
        // ammo_mod_he：head_shot / pierce 用 "y = 1"，其余是倍率
        val modifiers = TACZGunPackRuntimeRegistry.getSnapshot().attachments.getValue(ResourceLocation("tacz", "ammo_mod_he")).data.modifiers
        assertEquals(
            listOf(
                AttachmentModifierTooltip.Line(TextFormatting.GOLD, "tooltip.tacz.attachment.explosion"),
                AttachmentModifierTooltip.Line(TextFormatting.RED, "tooltip.tacz.attachment.weight.increase"),
                AttachmentModifierTooltip.Line(TextFormatting.RED, "tooltip.tacz.attachment.armor_ignore.decrease"),
                AttachmentModifierTooltip.Line(TextFormatting.GREEN, "tooltip.tacz.attachment.aim_inaccuracy.increase"),
                AttachmentModifierTooltip.Line(TextFormatting.RED, "tooltip.tacz.attachment.head_shot.decrease"),
                AttachmentModifierTooltip.Line(TextFormatting.RED, "tooltip.tacz.attachment.pierce.decrease"),
                AttachmentModifierTooltip.Line(TextFormatting.RED, "tooltip.tacz.attachment.rpm.decrease"),
            ),
            AttachmentModifierTooltip.lines(modifiers, defaultFireSoundDistance = 64),
        )
    }

    @Test
    fun `legacy ads_addend and weight fields still produce lines`() {
        val modifiers = TACZGunPackRuntimeRegistry.getSnapshot().attachments.getValue(ResourceLocation("tacz", "scope_98k")).data.modifiers
        assertEquals(
            listOf(
                AttachmentModifierTooltip.Line(TextFormatting.RED, "tooltip.tacz.attachment.ads.increase"),
                AttachmentModifierTooltip.Line(TextFormatting.RED, "tooltip.tacz.attachment.weight.increase"),
            ),
            AttachmentModifierTooltip.lines(modifiers, defaultFireSoundDistance = 64),
        )
    }

    @Test
    fun `scope tooltip shows zoom, shift hint and pack name without port only lines`() {
        val lines = tooltip(attachment("scope_98k")).map(::plain)
        assertTrue(lines.any { it.contains("x4.25") })
        assertTrue(lines.contains("tooltip.tacz.attachment.ads.increase"))
        assertTrue(lines.any { it.contains("[Shift]") || it == "tooltip.tacz.attachment.yaw.shift" })
        // 上游没有“类型”行和“Compatible guns: N”
        assertFalse(lines.any { it.startsWith("Compatible guns") })
        assertFalse(lines.any { it.equals("scope", ignoreCase = true) })
    }

    @Test
    fun `extended mag level line uses upstream colors`() {
        val raw = tooltip(attachment("extended_mag_2"))
        val levelLine = raw.single { plain(it).contains("extended_mag_level_2") || plain(it).contains("Capacity II") }
        assertTrue(levelLine.startsWith(TextFormatting.BLUE.toString()))
    }

    @Test
    fun `laser color line is marked for exact rgb redraw and prefers custom color`() {
        val stack = attachment("laser_peq15")
        val defaultLine = tooltip(stack).single { TooltipMarkers.kindOf(it) == TooltipMarkers.COLORED_TEXT }
        assertTrue(plain(defaultLine).contains("#FF6060"))
        assertEquals(0xFF6060, LegacyRuntimeTooltipSupport.attachmentLaserColor(stack))

        LegacyItems.ATTACHMENT.setLaserColor(stack, 0x55FF55)
        val customLine = tooltip(stack).single { TooltipMarkers.kindOf(it) == TooltipMarkers.COLORED_TEXT }
        assertTrue(plain(customLine).contains("#55FF55"))
        assertTrue(customLine.contains(TextFormatting.GREEN.toString()))
    }

    @Test
    fun `shift reserves a header and an icon grid for every supported gun`() {
        LegacyRuntimeTooltipSupport.shiftDown = { true }
        val stack = attachment("scope_acog_ta31")
        val guns = LegacyRuntimeTooltipSupport.supportGunIds(ResourceLocation("tacz", "scope_acog_ta31"))
        assertTrue(guns.isNotEmpty())

        val lines = tooltip(stack)
        val header = lines.indexOfFirst { TooltipMarkers.kindOf(it) == TooltipMarkers.SUPPORT_HEADER }
        val grid = lines.indexOfFirst { TooltipMarkers.kindOf(it) == TooltipMarkers.GUN_GRID }
        assertEquals(header + 1, grid)
        val reservedLines = TooltipMarkers.gridRows(guns.size) * TooltipMarkers.GRID_TEXT_LINES_PER_ROW
        // 网格之后紧跟枪包名
        assertTrue(plain(lines[grid + reservedLines]).isNotBlank())
        (grid + 1 until grid + reservedLines).forEach { assertEquals("", lines[it]) }
        assertFalse(lines.any { plain(it).contains("[Shift]") || plain(it) == "tooltip.tacz.attachment.yaw.shift" })
    }

    @Test
    fun `untranslated item name shows the raw key like upstream`() {
        // laser_peq15 是隐藏配件，枪包语言文件里没有它的名字；上游显示键名本身
        assertEquals("tacz.attachment.laser_peq15", LegacyItems.ATTACHMENT.getItemStackDisplayName(attachment("laser_peq15")))
        assertEquals("Lopro Tactical Laser", plain(LegacyItems.ATTACHMENT.getItemStackDisplayName(attachment("laser_lopro"))))
    }

    @Test
    fun `creative ordering follows upstream namespace then sort`() {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val ammoSorts = com.tacz.legacy.common.resource.TACZGunPackPresentation.sortedAmmos(snapshot).map { it.value.sort }
        assertTrue(ammoSorts.size > 1)
        assertEquals(ammoSorts.sorted(), ammoSorts)
        // 上游按 sort 排，不是按 ID 字母顺序
        val ammoIds = com.tacz.legacy.common.resource.TACZGunPackPresentation.sortedAmmos(snapshot).map { it.key.toString() }
        assertFalse(ammoIds == ammoIds.sorted())
        val gunSorts = com.tacz.legacy.common.resource.TACZGunPackPresentation.sortedGuns(snapshot).map { it.index.sort }
        assertEquals(gunSorts.sorted(), gunSorts)
    }

    @Test
    fun `markers are invisible formatting codes`() {
        val marker = TooltipMarkers.mark(TooltipMarkers.GUN_GRID)
        assertEquals("", plain(marker))
        assertEquals(TooltipMarkers.GUN_GRID, TooltipMarkers.kindOf("${TextFormatting.GRAY}$marker   "))
        assertEquals(TextFormatting.RED, TooltipMarkers.nearestFormatting(0xFF6060))
        assertEquals(1, TooltipMarkers.gridRows(0))
        assertEquals(1, TooltipMarkers.gridRows(16))
        assertEquals(2, TooltipMarkers.gridRows(17))
    }
}
