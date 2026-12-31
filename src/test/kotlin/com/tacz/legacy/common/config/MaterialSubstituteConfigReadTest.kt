package com.tacz.legacy.common.config

import com.tacz.legacy.common.application.gunsmith.ModernMaterials
import java.io.InputStreamReader
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.oredict.OreDictionary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class MaterialSubstituteConfigReadTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    @After
    fun tearDown() {
        LegacyConfigManager.clearRemoteServerConfig()
        MaterialSubstituteConfigRead.onChanged = null
        MaterialSubstituteConfigRead.reload(ServerConfigValues().materialSubstitutes)
    }

    private fun names(material: String): List<String> =
        MaterialSubstituteConfigRead.stacks(material).map { "${it.item.registryName!!.path}@${it.metadata}" }

    @Test
    fun `the default list has only the materials of the default pack`() {
        val materials = ServerConfigValues().materialSubstitutes.associate { it.substringBefore('=') to it.substringAfter('=') }
        assertEquals(
            setOf("copper_ingot", "copper_block", "netherite_ingot", "amethyst_shard", "shroomlight", "crying_obsidian").map { "minecraft:$it" }.toSet(),
            materials.keys,
        )
        assertEquals(listOf("skull@1"), names("minecraft:netherite_ingot"))
        assertEquals(emptyMap<String, Any>(), MaterialSubstituteConfigRead.unresolved())
        assertTrue(ModernMaterials.forMissingItem(ResourceLocation("minecraft:netherite_scrap")).isEmpty())
    }

    @Test
    fun `entries accept several items, metadata and ore names`() {
        MaterialSubstituteConfigRead.reload(listOf(
            " minecraft:blue_ice = minecraft:ice , minecraft:packed_ice ",
            "#forge:plates/steel=ore:ingotIron",
            "somemod:gear=minecraft:skull@*",
            "minecraft:chain=minecraft:iron_bars",
            "minecraft:chain=minecraft:string",
            "",
        ))
        assertEquals(listOf("ice@0", "packed_ice@0"), names("minecraft:blue_ice"))
        assertEquals(listOf("iron_ingot@0"), names("#forge:plates/steel"))
        assertEquals(listOf("skull@${OreDictionary.WILDCARD_VALUE}"), names("somemod:gear"))
        assertEquals("the same material twice adds up", listOf("iron_bars@0", "string@0"), names("minecraft:chain"))
        assertEquals("not a material of this list any more", emptyList<String>(), names("minecraft:copper_ingot"))
        // 战利品和图标只能用一种确定的物品
        val icon: ItemStack = ModernMaterials.firstForMissingItem(ResourceLocation("somemod:gear"))!!
        assertEquals(listOf(Items.SKULL, 0), listOf(icon.item, icon.metadata))
    }

    @Test
    fun `broken entries are skipped and unknown items are reported`() {
        MaterialSubstituteConfigRead.reload(listOf(
            "minecraft:chain", "minecraft:chain=", "=minecraft:string", "chain=minecraft:string", "minecraft:chain=some string",
            "minecraft:blue_ice=othermod:ice, minecraft:ice",
            "minecraft:raw_iron=othermod:raw_iron",
        ))
        assertEquals(emptyList<String>(), names("minecraft:chain"))
        assertEquals(listOf("ice@0"), names("minecraft:blue_ice"))
        assertEquals(mapOf("minecraft:raw_iron" to listOf("othermod:raw_iron")), MaterialSubstituteConfigRead.unresolved())
    }

    @Test
    fun `an item that exists is never replaced`() {
        MaterialSubstituteConfigRead.reload(listOf("minecraft:iron_ingot=minecraft:stick", "minecraft:charcoal=minecraft:stick"))
        assertTrue(ModernMaterials.forMissingItem(ResourceLocation("minecraft:iron_ingot")).isEmpty())
        assertEquals(Items.COAL, ModernMaterials.forMissingItem(ResourceLocation("minecraft:charcoal")).single().item)
    }

    @Test
    fun `values from the server apply until disconnect and only changes are announced`() {
        var changes = 0
        MaterialSubstituteConfigRead.onChanged = { changes++ }
        val revision = MaterialSubstituteConfigRead.revision
        LegacyConfigManager.applyRemoteServerConfig(ServerConfigValues())
        assertEquals(listOf(revision, 0), listOf(MaterialSubstituteConfigRead.revision, changes))
        LegacyConfigManager.applyRemoteServerConfig(ServerConfigValues(materialSubstitutes = listOf("minecraft:copper_ingot=minecraft:gold_ingot")))
        assertEquals(listOf("gold_ingot@0"), names("minecraft:copper_ingot"))
        LegacyConfigManager.clearRemoteServerConfig()
        assertEquals(listOf("redstone_block@0"), names("minecraft:copper_ingot"))
        assertEquals(listOf(revision + 2, 2), listOf(MaterialSubstituteConfigRead.revision, changes))
    }

    @Test
    fun `the warning is translated with the same placeholders`() {
        fun lang(name: String): Map<String, Int> =
            InputStreamReader(javaClass.getResourceAsStream("/assets/tacz/lang/$name.lang")!!, Charsets.UTF_8).readLines()
                .filter { it.startsWith("log.tacz.missing_materials.") }
                .associate { it.substringBefore('=') to Regex("%s").findAll(it).count() }
        val english = lang("en_us")
        assertEquals(8, english.size)
        assertEquals(english, lang("ko_kr"))
        assertEquals(english, lang("zh_cn"))
    }
}
