package com.tacz.legacy.common.item

import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.ResourceLocation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

class LegacyRuntimeTooltipSupportTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    private var gameDir: File? = null

    @After
    fun tearDown() {
        TACZGunPackRuntimeRegistry.clearForTests()
        gameDir?.deleteRecursively()
        gameDir = null
        LegacyConfigManager.client.enableTaczIdInTooltip = true
    }

    @Test
    fun `gun tooltip resolves runtime text hide flags`() {
        loadDemoPack()
        val gunItem = ModernKineticGunItem()
        val stack = ItemStack(gunItem)
        val gunId = ResourceLocation("demo", "test_rifle")

        gunItem.setGunId(stack, gunId)
        gunItem.setCurrentAmmoCount(stack, 12)
        gunItem.setBulletInBarrel(stack, true)
        gunItem.setFireMode(stack, FireMode.AUTO)

        assertEquals("Demo Rifle", LegacyRuntimeTooltipSupport.resolveDisplayName(stack, "fallback"))
        assertTrue(LegacyRuntimeTooltipSupport.isContinuousBurst(gunId))

        val tooltip = mutableListOf<String>()
        LegacyRuntimeTooltipSupport.appendTooltip(stack, tooltip, advanced = true)

        // 与上游 ClientGunTooltip 相同的结构：描述 → 弹药名/数量 → 等级/类型/伤害 → 穿甲/爆头/移速 → 改装提示 → 枪包名
        val plain = tooltip.map { line -> line.replace(Regex("§."), "").trim() }
        val description = plain.indexOfFirst { it.contains("Reliable demo rifle.") }
        val ammoName = plain.indexOfFirst { it == "Demo Round" }
        assertEquals(TooltipLineKind.GUN_AMMO_NAME, TooltipMarkers.kindOf(tooltip[ammoName]))
        assertTrue(description in 0 until ammoName)
        assertEquals("13/31", plain[ammoName + 1])
        val damage = plain.indexOfFirst { it.startsWith("Damage") }
        assertTrue(damage > ammoName && plain[damage].endsWith("8"))
        // 测试环境没有语言文件：与上游一样显示键名
        assertTrue(plain.any { it.startsWith("Type") && it.contains("tacz.type.rifle.name") })
        assertTrue(plain.any { it.contains("25%") && it.contains("Armor") })
        assertTrue(plain.any { it.contains("150%") && it.contains("Headshot") })
        // 默认 WeightSpeedMultiplier 0.015 × 重量 3.4 = -5.1%
        assertTrue(plain.any { it.contains("-5.1%") })
        assertTrue(plain.any { it.contains("Z") && it.contains("Attachments") })
        assertTrue(plain.any { it == "Demo Pack" })
        assertEquals("GunId: \"demo:test_rifle\"", plain.last())
        // 上游提示里没有发射模式 / RPM / 重量行
        assertFalse(plain.any { it.contains("Fire Mode") || it.startsWith("RPM") })
    }

    @Test
    fun `gun tooltip shows dummy ammo and inventory mode like upstream`() {
        loadDemoPack()
        val gunItem = ModernKineticGunItem()
        val stack = ItemStack(gunItem)
        gunItem.setGunId(stack, ResourceLocation("demo", "test_rifle"))
        gunItem.setCurrentAmmoCount(stack, 12)
        gunItem.setBulletInBarrel(stack, true)
        gunItem.setDummyAmmoAmount(stack, 90)

        val tooltip = mutableListOf<String>()
        LegacyRuntimeTooltipSupport.appendTooltip(stack, tooltip, advanced = false)
        assertTrue(tooltip.map { it.replace(Regex("§."), "").trim() }.contains("13/31 (90)"))

        // 膛内没有子弹时，上限也不加 1
        gunItem.setBulletInBarrel(stack, false)
        tooltip.clear()
        LegacyRuntimeTooltipSupport.appendTooltip(stack, tooltip, advanced = false)
        assertTrue(tooltip.map { it.replace(Regex("§."), "").trim() }.contains("12/30 (90)"))
    }

    @Test
    fun `hide flags suppress matching gun tooltip sections`() {
        loadDemoPack()
        val gunItem = ModernKineticGunItem()
        val stack = ItemStack(gunItem)
        val gunId = ResourceLocation("demo", "test_rifle")

        gunItem.setGunId(stack, gunId)
        gunItem.setCurrentAmmoCount(stack, 12)
        gunItem.setBulletInBarrel(stack, true)
        gunItem.setFireMode(stack, FireMode.AUTO)
        GunTooltipPart.setHideFlags(stack, GunTooltipPart.DESCRIPTION.mask or GunTooltipPart.PACK_INFO.mask)

        val tooltip = mutableListOf<String>()
        LegacyRuntimeTooltipSupport.appendTooltip(stack, tooltip, advanced = true)

        assertFalse(tooltip.any { it.contains("Reliable demo rifle.") })
        assertFalse(tooltip.any { it.contains("Demo Pack") })
        assertTrue(tooltip.any { it.contains("demo:test_rifle") })
    }

    @Test
    fun `ammo box tooltip shows count and usage`() {
        loadDemoPack()
        val ammoBoxItem = AmmoBoxItem()
        val stack = ItemStack(ammoBoxItem)
        val ammoId = ResourceLocation("demo", "test_round")

        ammoBoxItem.setAmmoId(stack, ammoId)
        ammoBoxItem.setAmmoCount(stack, 42)

        val tooltip = mutableListOf<String>()
        LegacyRuntimeTooltipSupport.appendTooltip(stack, tooltip, advanced = true)

        // 上游 ClientAmmoBoxTooltip：弹药图标 + 弹药名（金色）+ 数量，然后是用法；不显示弹药自己的描述
        val ammoLine = tooltip.indexOfFirst { TooltipMarkers.kindOf(it) == TooltipLineKind.BOX_AMMO_NAME }
        assertTrue(ammoLine >= 0)
        assertTrue(tooltip[ammoLine].contains(net.minecraft.util.text.TextFormatting.GOLD.toString()))
        assertTrue(tooltip[ammoLine].contains("Demo Round"))
        assertTrue(tooltip[ammoLine + 1].contains("42"))
        assertFalse(tooltip.any { it.contains("Standard range ammo.") })
        assertTrue(tooltip.any { it.contains("Deposit Ammo") || it.contains("存入弹药") || it.contains("usage.deposit") })
        // 上游 TooltipEvent 不给弹药盒加 ID 行
        assertFalse(tooltip.any { it.contains("demo:test_round") })
    }

    @Test
    fun `ammo tooltip shows untranslated text as is like upstream`() {
        loadDemoPack()
        val ammoItem = AmmoItem()
        val stack = ItemStack(ammoItem)
        ammoItem.setAmmoId(stack, ResourceLocation("demo", "test_round"))
        val tooltip = mutableListOf<String>()
        ammoItem.addInformation(stack, null, tooltip, net.minecraft.client.util.ITooltipFlag.TooltipFlags.NORMAL)
        // 演示包的提示是字面文本，没有翻译：原样显示，再加枪包名
        assertEquals(listOf("Standard range ammo.", "Demo Pack"), tooltip.map { it.replace(Regex("§."), "") })
    }

    @Test
    fun `ammo box durability bar matches upstream width and visibility`() {
        loadDemoPack()
        val ammoBoxItem = AmmoBoxItem()
        val stack = ItemStack(ammoBoxItem)
        assertFalse(ammoBoxItem.showDurabilityBar(stack))
        ammoBoxItem.setAmmoId(stack, ResourceLocation("demo", "test_round"))
        ammoBoxItem.setAmmoCount(stack, 96)
        assertTrue(ammoBoxItem.showDurabilityBar(stack))
        // 64 × AmmoBoxStackSize 3 × (铁 0 + 1) = 192；96 发 → 上游条宽 (int)(1 + 12 × 0.5) = 7
        fun vanillaWidth(): Int = Math.round(13.0f - ammoBoxItem.getDurabilityForDisplay(stack).toFloat() * 13.0f)
        assertEquals(7, vanillaWidth())
        ammoBoxItem.setAmmoLevel(stack, AmmoBoxItem.GOLD_LEVEL)
        assertEquals(4, vanillaWidth())
        ammoBoxItem.setAmmoCount(stack, 10_000)
        assertEquals(13, vanillaWidth())
        assertEquals(0x00FF00, ammoBoxItem.getRGBDurabilityForDisplay(stack) and 0xFFFFFF)

        ammoBoxItem.setCreative(stack, true)
        assertFalse(ammoBoxItem.showDurabilityBar(stack))
        // 铁弹药盒名称不带颜色
        assertFalse(ammoBoxItem.getItemStackDisplayName(ItemStack(ammoBoxItem)).startsWith("\u00a7"))
    }

    @Test
    fun `creative ammo box shows infinity and yellow usage while empty box has no ammo line`() {
        loadDemoPack()
        val ammoBoxItem = AmmoBoxItem()
        val creative = ItemStack(ammoBoxItem)
        ammoBoxItem.setAmmoId(creative, ResourceLocation("demo", "test_round"))
        ammoBoxItem.setCreative(creative, true)
        val creativeTooltip = mutableListOf<String>()
        LegacyRuntimeTooltipSupport.appendTooltip(creative, creativeTooltip, advanced = false)
        assertTrue(creativeTooltip.any { it.trim().endsWith("\u221e") })
        assertTrue(creativeTooltip.last().startsWith(net.minecraft.util.text.TextFormatting.YELLOW.toString()))

        val empty = ItemStack(ammoBoxItem)
        val emptyTooltip = mutableListOf<String>()
        LegacyRuntimeTooltipSupport.appendTooltip(empty, emptyTooltip, advanced = false)
        assertFalse(emptyTooltip.any { TooltipMarkers.kindOf(it) == TooltipLineKind.BOX_AMMO_NAME })
        assertEquals(2, emptyTooltip.size)
    }

      @Test
      fun `resolve gun display id prefers stack override and falls back safely`() {
        loadDemoPack()
        val gunItem = ModernKineticGunItem()
        val stack = ItemStack(gunItem)
        val gunId = ResourceLocation("demo", "test_rifle")

        gunItem.setGunId(stack, gunId)

        assertEquals(
          ResourceLocation("demo", "test_rifle_display"),
          LegacyRuntimeTooltipSupport.resolveGunDisplayId(stack, gunItem),
        )

        stack.tagCompound = NBTTagCompound().apply {
          setString(LegacyRuntimeTooltipSupport.GUN_DISPLAY_ID_TAG, "demo:test_rifle_display_override")
        }
        assertEquals(
          ResourceLocation("demo", "test_rifle_display_override"),
          LegacyRuntimeTooltipSupport.resolveGunDisplayId(stack, gunItem),
        )

        stack.tagCompound = NBTTagCompound().apply {
          setString(LegacyRuntimeTooltipSupport.GUN_DISPLAY_ID_TAG, "demo:missing_display")
        }
        assertEquals(
          ResourceLocation("demo", "test_rifle_display"),
          LegacyRuntimeTooltipSupport.resolveGunDisplayId(stack, gunItem),
        )

        assertNull(LegacyRuntimeTooltipSupport.resolveGunDisplayId(ItemStack.EMPTY))
      }

    private fun loadDemoPack() {
        val root = Files.createTempDirectory("tacz-tooltip-runtime").toFile()
        gameDir = root
        val packRoot = File(root, "tacz/demo_pack")
        writeJson(File(packRoot, "gunpack.meta.json"), """
            {
              "namespace": "demo"
            }
        """.trimIndent())
        writeJson(File(packRoot, "assets/demo/gunpack_info.json"), """
            {
              "name": "Demo Pack",
              "version": "1.0.0"
            }
        """.trimIndent())
        writeJson(File(packRoot, "data/demo/index/guns/test_rifle.json"), """
            {
              "name": "Demo Rifle",
              "tooltip": "Reliable demo rifle.",
              "display": "demo:test_rifle_display",
              "data": "demo:test_rifle_data",
              "type": "rifle",
              "item_type": "modern_kinetic"
            }
        """.trimIndent())
        writeJson(File(packRoot, "data/demo/data/guns/test_rifle_data.json"), """
            {
              "ammo": "demo:test_round",
              "ammo_amount": 30,
              "rpm": 600,
              "weight": 3.4,
              "aim_time": 0.15,
              "draw_time": 0.2,
              "put_away_time": 0.2,
              "bolt": "closed_bolt",
              "fire_mode": ["auto", "burst"],
              "burst_data": {
                "continuous_shoot": true,
                "count": 3,
                "min_interval": 0.1
              },
              "bullet": {
                "damage": 8,
                "extra_damage": {
                  "armor_ignore": 0.25,
                  "head_shot_multiplier": 1.5
                }
              },
              "reload": {
                "type": "magazine"
              },
              "allow_attachment_types": []
            }
        """.trimIndent())
        writeJson(File(packRoot, "data/demo/index/ammo/test_round.json"), """
            {
              "name": "Demo Round",
              "tooltip": "Standard range ammo.",
              "display": "demo:test_round_display",
              "stack_size": 64
            }
        """.trimIndent())
        writeJson(File(packRoot, "assets/demo/display/guns/test_rifle_display.json"), """
            {
              "hud": "demo:gun/hud/test_rifle"
            }
        """.trimIndent())
        writeJson(File(packRoot, "assets/demo/display/guns/test_rifle_display_override.json"), """
            {
              "hud": "demo:gun/hud/test_rifle_override",
              "ammo_count_style": "percent"
            }
        """.trimIndent())

        TACZGunPackRuntimeRegistry.clearForTests()
        TACZGunPackRuntimeRegistry.reload(root)
        LegacyConfigManager.client.enableTaczIdInTooltip = true
    }

    private fun writeJson(target: File, content: String) {
        target.parentFile.mkdirs()
        target.writeText(content, StandardCharsets.UTF_8)
    }
}
