package com.tacz.legacy.common.application.gunsmith

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.GunPackReport
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LegacyGunSmithingRuntimeTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }

        @JvmStatic
        @AfterClass
        fun tearDown() {
            TACZGunPackRuntimeRegistry.clearForTests()
        }
    }

    @Test
    fun `default pack recipes parse tag materials and gun result groups`() {
        withDefaultPackSnapshot {
            val recipe = LegacyGunSmithingRuntime.recipes().values.firstOrNull { parsed ->
                val gun = parsed.result.item as? IGun ?: return@firstOrNull false
                gun.getGunId(parsed.result) == ResourceLocation("tacz", "ak47")
            }
            assertNotNull(recipe)
            recipe!!
            assertEquals(ResourceLocation("tacz", "rifle"), recipe.group)
            assertEquals(3, recipe.materials.size)
            assertTrue(recipe.materials.all { it.ingredient.getMatchingStacks().isNotEmpty() })
            assertTrue(recipe.materials[0].ingredient.getMatchingStacks().any { stack -> stack.item == net.minecraft.init.Items.IRON_INGOT })
        }
    }

    @Test
    fun `every default pack recipe can be crafted with vanilla items`() {
        withDefaultPackSnapshot {
            val recipes = LegacyGunSmithingRuntime.recipes()
            assertEquals(TACZGunPackRuntimeRegistry.getSnapshot().recipes.keys, recipes.keys)
            val unusable = recipes.values.filter { recipe -> recipe.materials.isEmpty() || recipe.materials.any { it.ingredient.getMatchingStacks().isEmpty() } }
            assertEquals(emptyList<ResourceLocation>(), unusable.map { it.id })
            assertEquals("no warning with the default settings", emptyMap<String, Any>(), GunPackReport.missingMaterials())

            fun materials(path: String) = recipes.getValue(ResourceLocation("tacz", path)).materials.map { it.ingredient.getMatchingStacks().first().item }
            val quartz = net.minecraft.init.Items.QUARTZ
            val seaLantern = net.minecraft.item.Item.getItemFromBlock(net.minecraft.init.Blocks.SEA_LANTERN)
            assertTrue(materials("attachments/scope_acog_ta31").contains(quartz))
            assertTrue(materials("attachments/sight_infitac_fmp13").containsAll(listOf(quartz, seaLantern)))
            assertTrue(materials("attachments/ammo_mod_hp").contains(net.minecraft.item.Item.getItemFromBlock(net.minecraft.init.Blocks.OBSIDIAN)))
        }
    }

    @Test
    fun `recipe tabs use the mod namespace and missing results are dropped`() {
        withCustomSnapshot(includeAllowTags = true) {
            val recipes = LegacyGunSmithingRuntime.recipes()
            fun group(path: String) = recipes[ResourceLocation("demo", path)]?.group
            assertEquals(ResourceLocation("tacz", "scope"), group("craft_scope"))
            // 没写分类的自定义产物不出现在任何分类里
            assertEquals(ResourceLocation("tacz", "empty"), group("craft_custom"))
            assertEquals(null, group("craft_missing_gun"))
            // 列表里的矿物词典材料不能丢
            val materials = recipes.getValue(ResourceLocation("demo", "craft_custom")).materials.single().ingredient
            assertTrue(materials.apply(ItemStack(net.minecraft.init.Items.IRON_INGOT)))
            assertTrue(materials.apply(ItemStack(net.minecraft.init.Items.STICK)))
        }
    }

    @Test
    fun `backported items are preferred over substitutes`() {
        fun item(id: String) = net.minecraft.item.Item().setRegistryName(ResourceLocation(id))
        val shard = item("somebackport:amethyst_shard")
        val light = item("nether:shroomlight")
        val copper = item("oldstyle:blockcopper")
        val secondCopper = item("another:copper_block")
        val crying = item("nb:cry_obi")
        val items = listOf(item("other:amethyst_block"), shard, light, copper, secondCopper, item("other:waxed_copper_block"), crying)
        assertEquals(listOf(shard), ModernMaterials.findBackports("amethyst_shard", items))
        assertEquals(listOf(light), ModernMaterials.findBackports("shroomlight", items))
        // 装了几个回移植模组时，每个模组的物品都能用
        assertEquals(listOf(secondCopper, copper), ModernMaterials.findBackports("copper_block", items))
        assertEquals(listOf(crying), ModernMaterials.findBackports("crying_obsidian", items))
        assertEquals(emptyList<Any>(), ModernMaterials.findBackports("netherite_ingot", items))
    }

    @Test
    fun `gun recipe attachments fall back to direct attachment slots when allow tags are absent`() {
      withCustomSnapshot(includeAllowTags = false) {
            val recipes = LegacyGunSmithingRuntime.recipes()
            val rifleRecipe = recipes.values.first { parsed ->
                val gun = parsed.result.item as? IGun ?: return@first false
                gun.getGunId(parsed.result) == ResourceLocation("demo", "test_rifle")
            }
            assertEquals(ResourceLocation("tacz", "rifle"), rifleRecipe.group)
            assertEquals(
                ResourceLocation("demo", "test_scope"),
                LegacyItems.MODERN_KINETIC_GUN.getAttachmentId(rifleRecipe.result, AttachmentType.SCOPE),
            )
            assertTrue(rifleRecipe.result.tagCompound?.hasKey("AttachmentSCOPE") == true)
      }
    }

    @Test
    fun `by-hand filters use real ammo and attachment compatibility`() {
      withCustomSnapshot(includeAllowTags = true) {
            val heldGun = ItemStack(LegacyItems.MODERN_KINETIC_GUN)
            LegacyItems.MODERN_KINETIC_GUN.setGunId(heldGun, ResourceLocation("demo", "test_rifle"))
            val visible = LegacyGunSmithingRuntime.visibleRecipes(
                blockId = ResourceLocation("demo", "demo_table"),
                selectedTab = null,
                selectedNamespaces = emptySet(),
                searchText = "",
                heldStack = heldGun,
                byHandOnly = true,
            )
            assertTrue(visible.any { it.result.item == LegacyItems.ATTACHMENT })
            assertTrue(visible.any { it.result.item == LegacyItems.AMMO })
            assertFalse(visible.any { it.result.item == LegacyItems.MODERN_KINETIC_GUN })
        }
    }

    @Test
    fun `recipes follow the index sort inside the default pack`() {
        withDefaultPackSnapshot {
            val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
            val pistols = visible("tacz:gun_smith_table").filter { it.group == ResourceLocation("tacz", "pistol") }
            val sorts = pistols.map { snapshot.guns.getValue(LegacyItems.MODERN_KINETIC_GUN.getGunId(it.result)).index.sort }
            assertTrue(sorts.size > 1)
            assertEquals(sorts.sorted(), sorts)
        }
    }

    @Test
    fun `by-hand filter is ignored for items it cannot match`() {
        withDefaultPackSnapshot {
            val all = visible("tacz:gun_smith_table")
            assertEquals(all, visible("tacz:gun_smith_table", held = ItemStack.EMPTY, byHand = true))
            assertEquals(all, visible("tacz:gun_smith_table", held = ItemStack(net.minecraft.init.Items.APPLE), byHand = true))
            assertFalse(LegacyGunSmithingRuntime.canFilterByHeldItem(ItemStack.EMPTY))
            val ammo = ItemStack(LegacyItems.AMMO).also { LegacyItems.AMMO.setAmmoId(it, ResourceLocation("tacz", "762x39")) }
            assertTrue(LegacyGunSmithingRuntime.canFilterByHeldItem(ammo))
            val guns = visible("tacz:gun_smith_table", held = ammo, byHand = true)
            assertTrue(guns.any { LegacyGunSmithingRuntime.resultContentId(it.result) == ResourceLocation("tacz", "ak47") })
            assertTrue(guns.all { it.result.item is IGun })
        }
    }

    private fun visible(blockId: String, held: ItemStack = ItemStack.EMPTY, byHand: Boolean = false) =
        LegacyGunSmithingRuntime.visibleRecipes(ResourceLocation(blockId), null, emptySet(), "", held, byHand)

    private fun withDefaultPackSnapshot(block: () -> Unit) {
        val gameDir = Files.createTempDirectory("tacz-gunsmith-default").toFile()
        try {
            TACZGunPackRuntimeRegistry.clearForTests()
            DefaultGunPackExporter.exportIfNeeded(gameDir)
            TACZGunPackRuntimeRegistry.getSnapshot()
            block()
        } finally {
            TACZGunPackRuntimeRegistry.clearForTests()
            gameDir.deleteRecursively()
        }
    }

    private fun withCustomSnapshot(includeAllowTags: Boolean, block: () -> Unit) {
        val gameDir = Files.createTempDirectory("tacz-gunsmith-custom").toFile()
        try {
            TACZGunPackRuntimeRegistry.clearForTests()
            val root = File(gameDir, "tacz").apply { mkdirs() }
        createGunsmithDemoPack(File(root, "gunsmith_demo.zip"), includeAllowTags)
            TACZGunPackRuntimeRegistry.reload(gameDir)
            block()
        } finally {
            TACZGunPackRuntimeRegistry.clearForTests()
            gameDir.deleteRecursively()
        }
    }

    private fun createGunsmithDemoPack(target: File, includeAllowTags: Boolean) {
        FileOutputStream(target).use { output ->
            ZipOutputStream(output).use { zip ->
                writeEntry(zip, "gunpack.meta.json", """
                    {
                      "namespace": "demo"
                    }
                """.trimIndent())
                writeEntry(zip, "assets/demo/gunpack_info.json", """
                    {
                      "name": "demo.pack.name",
                      "desc": "demo.pack.desc",
                      "version": "1.0.0",
                      "license": "MIT",
                      "authors": ["Copilot"],
                      "date": "2026-03-06"
                    }
                """.trimIndent())
                writeEntry(zip, "assets/demo/lang/en_us.json", """
                    {
                      "demo.pack.name": "Demo Pack",
                      "demo.pack.desc": "Demo gunsmith pack",
                      "demo.gun.test_rifle.name": "Demo Rifle",
                      "demo.attachment.test_scope.name": "Demo Scope",
                      "demo.ammo.test_round.name": "Demo Round",
                      "demo.block.demo_table.name": "Demo Table",
                      "demo.tab.rifle": "Rifle",
                      "demo.tab.scope": "Scope",
                      "demo.tab.ammo": "Ammo"
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/index/guns/test_rifle.json", """
                    {
                      "name": "demo.gun.test_rifle.name",
                      "data": "demo:test_rifle_data",
                      "type": "rifle",
                      "item_type": "modern_kinetic"
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/data/guns/test_rifle_data.json", """
                    {
                      "ammo": "demo:test_round",
                      "ammo_amount": 30,
                      "rpm": 600,
                      "aim_time": 0.15,
                      "allow_attachment_types": ["scope"]
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/index/attachments/test_scope.json", """
                    {
                      "name": "demo.attachment.test_scope.name",
                      "data": "demo:test_scope_data",
                      "type": "scope"
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/data/attachments/test_scope_data.json", "{}")
                writeEntry(zip, "data/demo/index/ammo/test_round.json", """
                    {
                      "name": "demo.ammo.test_round.name",
                      "stack_size": 16
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/index/blocks/demo_table.json", """
                    {
                      "name": "demo.block.demo_table.name",
                      "data": "demo:demo_table_data",
                      "id": "tacz:gun_smith_table"
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/data/blocks/demo_table_data.json", """
                    {
                      "filter": "demo:default",
                      "tabs": [
                        {
                          "id": "tacz:rifle",
                          "name": "demo.tab.rifle",
                          "icon": {
                            "item": "tacz:modern_kinetic_gun",
                            "nbt": {
                              "GunId": "demo:test_rifle"
                            }
                          }
                        },
                        {
                          "id": "tacz:scope",
                          "name": "demo.tab.scope",
                          "icon": {
                            "item": "tacz:attachment",
                            "nbt": {
                              "AttachmentId": "demo:test_scope"
                            }
                          }
                        },
                        {
                          "id": "tacz:ammo",
                          "name": "demo.tab.ammo",
                          "icon": {
                            "item": "tacz:ammo",
                            "nbt": {
                              "AmmoId": "demo:test_round"
                            }
                          }
                        }
                      ]
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/recipe_filters/default.json", """
                    {
                      "whitelist": [],
                      "blacklist": []
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/recipes/craft_scope.json", """
                    {
                      "type": "tacz:gun_smith_table_crafting",
                      "materials": [
                        {
                          "item": {
                            "item": "minecraft:stick"
                          },
                          "count": 2
                        }
                      ],
                      "result": {
                        "type": "attachment",
                        "id": "demo:test_scope",
                        "group": "scope"
                      }
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/recipes/craft_missing_gun.json", """
                    {
                      "type": "tacz:gun_smith_table_crafting",
                      "materials": [{ "item": { "item": "minecraft:stick" } }],
                      "result": { "type": "gun", "id": "demo:not_installed" }
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/recipes/craft_custom.json", """
                    {
                      "type": "tacz:gun_smith_table_crafting",
                      "materials": [{ "item": [{ "type": "forge:ore_dict", "ore": "ingotIron" }, { "item": "minecraft:stick" }] }],
                      "result": { "type": "custom", "item": { "item": "minecraft:bow" } }
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/recipes/craft_rifle.json", """
                    {
                      "type": "tacz:gun_smith_table_crafting",
                      "materials": [
                        {
                          "item": {
                            "item": "minecraft:stick"
                          },
                          "count": 4
                        }
                      ],
                      "result": {
                        "type": "gun",
                        "id": "demo:test_rifle",
                        "attachments": {
                          "scope": "demo:test_scope"
                        }
                      }
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/recipes/craft_ammo.json", """
                    {
                      "type": "tacz:gun_smith_table_crafting",
                      "materials": [
                        {
                          "item": {
                            "tag": "forge:ingots/iron"
                          },
                          "count": 1
                        }
                      ],
                      "result": {
                        "type": "ammo",
                        "id": "demo:test_round"
                      }
                    }
                """.trimIndent())
                    if (includeAllowTags) {
                      writeEntry(zip, "data/demo/tacz_tags/allow_attachments/test_rifle.json", """
                        ["demo:test_scope"]
                      """.trimIndent())
                    }
            }
        }
    }

    private fun writeEntry(zip: ZipOutputStream, path: String, content: String) {
        zip.putNextEntry(ZipEntry(path))
        zip.write(content.toByteArray(StandardCharsets.UTF_8))
        zip.closeEntry()
    }
}
