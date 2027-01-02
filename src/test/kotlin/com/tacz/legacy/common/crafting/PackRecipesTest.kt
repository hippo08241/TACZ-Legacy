package com.tacz.legacy.common.crafting

import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
import com.tacz.legacy.common.config.MaterialSubstituteConfigRead
import com.tacz.legacy.common.config.ServerConfigValues
import com.tacz.legacy.common.resource.GunPackReport
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import java.io.File
import java.nio.file.Files
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.init.Blocks
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.inventory.Container
import net.minecraft.inventory.InventoryCrafting
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.nbt.JsonToNBT
import net.minecraftforge.oredict.OreDictionary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class PackRecipesTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    private val gameDirectory: File = Files.createTempDirectory("tacz-pack-recipes").toFile()

    @After
    fun tearDown() {
        TACZGunPackRuntimeRegistry.clearForTests()
        MaterialSubstituteConfigRead.reload(ServerConfigValues().materialSubstitutes)
        gameDirectory.deleteRecursively()
    }

    private fun load(vararg recipes: Pair<String, String>) {
        val pack = File(gameDirectory, "tacz/demo")
        File(pack, "data/demo/recipes").mkdirs()
        File(pack, "gunpack.meta.json").writeText("""{"namespace":"demo"}""")
        File(pack, "assets/demo").mkdirs()
        File(pack, "assets/demo/gunpack_info.json").writeText("""{"name":"Demo","version":"1.2.3"}""")
        recipes.forEach { (name, json) -> File(pack, "data/demo/recipes/$name.json").writeText(json) }
        TACZGunPackRuntimeRegistry.reload(gameDirectory)
    }

    private fun grid(vararg rows: List<Any?>, size: Int = 3): InventoryCrafting {
        val inventory = InventoryCrafting(object : Container() {
            override fun canInteractWith(player: EntityPlayer): Boolean = true
        }, size, size)
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, content ->
                inventory.setInventorySlotContents(x + y * size, when (content) {
                    is Item -> ItemStack(content)
                    is ItemStack -> content
                    else -> ItemStack.EMPTY
                })
            }
        }
        return inventory
    }

    private fun craft(inventory: InventoryCrafting): ItemStack = PackCraftingDispatcher().getCraftingResult(inventory)

    @Test
    fun `shaped recipes work anywhere in the grid and mirrored`() {
        load("bow" to """{"type":"minecraft:crafting_shaped","pattern":["   "," IS"," I "],"key":{"I":{"tag":"forge:ingots/iron"},"S":{"item":"minecraft:stick"}},"result":{"item":"minecraft:bow","count":2}}""")
        val iron = Items.IRON_INGOT
        val stick = Items.STICK
        assertEquals(2, craft(grid(listOf(iron, stick), listOf(iron))).count)
        assertEquals(Items.BOW, craft(grid(emptyList(), listOf(null, iron, stick), listOf(null, iron))).item)
        assertEquals("mirrored", Items.BOW, craft(grid(listOf(stick, iron), listOf(null, iron))).item)
        assertEquals("2x2 inventory grid", Items.BOW, craft(grid(listOf(iron, stick), listOf(iron), size = 2)).item)
        assertTrue("missing item", craft(grid(listOf(iron, stick))).isEmpty)
        assertTrue("extra item", craft(grid(listOf(iron, stick, stick), listOf(iron))).isEmpty)
        assertTrue("empty grid", craft(grid()).isEmpty)
    }

    @Test
    fun `shapeless recipes check nbt and ignore the order`() {
        load("apple" to """{"type":"crafting_shapeless","ingredients":[{"item":"minecraft:stick"},{"type":"forge:partial_nbt","item":"minecraft:stick","nbt":{"A":1}}],"result":{"item":"minecraft:apple","nbt":{"B":2}}}""")
        val plain = ItemStack(Items.STICK)
        val tagged = ItemStack(Items.STICK).apply { tagCompound = JsonToNBT.getTagFromJson("{A:1,C:3}") }
        assertEquals(2, craft(grid(listOf(null, tagged), listOf(plain))).tagCompound!!.getInteger("B"))
        assertEquals(Items.APPLE, craft(grid(listOf(plain, tagged))).item)
        assertTrue(craft(grid(listOf(plain, plain.copy()))).isEmpty)
        assertTrue(craft(grid(listOf(plain, tagged, Items.STICK))).isEmpty)
        // 每次合成都是新的物品，不会改到配方里的产物
        craft(grid(listOf(plain, tagged))).tagCompound!!.setInteger("B", 9)
        assertEquals(2, craft(grid(listOf(plain, tagged))).tagCompound!!.getInteger("B"))
    }

    @Test
    fun `broken recipes are reported and never become cheaper`() {
        load(
            "no_tag" to """{"type":"minecraft:crafting_shaped","pattern":["XI"],"key":{"X":{"tag":"demo:nothing"},"I":{"item":"minecraft:iron_ingot"}},"result":{"item":"minecraft:apple"}}""",
            "furnace" to """{"type":"minecraft:smelting","ingredient":{"item":"minecraft:stick"},"result":"minecraft:coal"}""",
            "smith" to """{"type":"tacz:gun_smith_table_crafting","materials":[{"item":{"tag":"demo:nothing"}}],"result":{"type":"custom","item":{"item":"minecraft:bow"}}}""",
            "other_mod" to """{"type":"minecraft:crafting_shapeless","conditions":[{"type":"forge:item_exists","item":"not_installed:thing"}],"ingredients":[{"item":"minecraft:apple"}],"result":{"item":"not_installed:thing"}}""",
            "not_other_mod" to """{"type":"minecraft:crafting_shapeless","conditions":[{"type":"forge:not","value":{"type":"forge:item_exists","item":"not_installed:thing"}}],"ingredients":[{"item":"minecraft:apple"}],"result":{"item":"minecraft:golden_apple"}}""",
        )
        assertTrue("an unknown tag is not an empty slot", craft(grid(listOf(null, Items.IRON_INGOT))).isEmpty)
        assertEquals(Items.GOLDEN_APPLE, craft(grid(listOf(Items.APPLE))).item)
        assertEquals(listOf("not_other_mod"), PackRecipes.crafting().recipes.map { it.id.path })
        assertEquals("the gun smith table still lists it", setOf("smith"), LegacyGunSmithingRuntime.recipes().keys.map { it.path }.toSet())

        val issues = GunPackReport.issues()
        assertEquals(setOf("no_tag", "furnace", "smith"), issues.map { it.substringAfter("demo:").substringBefore(':') }.toSet())
        assertEquals(issues, GunPackReport.issues("demo"))
        assertEquals(emptyList<String>(), GunPackReport.issues("other"))
        val pack = GunPackReport.packs().single()
        assertEquals(listOf("demo", "1.2.3", 2), listOf(pack.namespace, pack.version, pack.recipes))
    }

    @Test
    fun `missing materials are reported and a substitute brings the recipes back`() {
        load(
            "table" to """{"type":"minecraft:crafting_shapeless","ingredients":[{"item":"minecraft:blue_ice"},{"item":"minecraft:stick"},{"item":"somemod:gear"}],"result":{"item":"minecraft:apple"}}""",
            "smith" to """{"type":"tacz:gun_smith_table_crafting","materials":[{"item":{"item":"minecraft:blue_ice"}},{"item":{"tag":"forge:plates/steel"}}],"result":{"type":"custom","item":{"item":"minecraft:bow"}}}""",
            "fine" to """{"type":"tacz:gun_smith_table_crafting","materials":[{"item":{"tag":"forge:ingots/copper"}}],"result":{"type":"custom","item":{"item":"minecraft:bow"}}}""",
        )
        fun missing() = GunPackReport.missingMaterials().mapValues { (_, recipes) -> recipes.map { it.path }.toSet() }
        assertEquals(mapOf("minecraft:blue_ice" to setOf("table", "smith"), "somemod:gear" to setOf("table"), "#forge:plates/steel" to setOf("smith")), missing())
        assertEquals("minecraft:blue_ice", missing().keys.first())
        assertEquals(setOf("fine"), LegacyGunSmithingRuntime.recipes().keys.map { it.path }.toSet())

        MaterialSubstituteConfigRead.reload(listOf("minecraft:blue_ice=minecraft:ice", "somemod:gear=minecraft:skull@1", "#forge:plates/steel=ore:ingotIron"))
        assertEquals("the copper entry was removed", mapOf("minecraft:copper_ingot" to setOf("fine")), missing())
        assertEquals(setOf("fine", "smith"), LegacyGunSmithingRuntime.recipes().keys.map { it.path }.toSet())
        val wither = ItemStack(Items.SKULL, 1, 1)
        assertEquals(Items.APPLE, craft(grid(listOf(Item.getItemFromBlock(Blocks.ICE), Items.STICK, wither))).item)
        assertTrue(craft(grid(listOf(Item.getItemFromBlock(Blocks.ICE), Items.STICK, Items.SKULL))).isEmpty)
    }

    @Test
    fun `recipes queried without a world during startup are read again afterwards`() {
        load("bow" to """{"type":"minecraft:crafting_shapeless","ingredients":[{"tag":"forge:ingots/testium"}],"result":{"item":"minecraft:bow"}}""")
        val inventory = grid(listOf(Items.BRICK))
        assertFalse(PackCraftingDispatcher().matches(inventory, null))
        // 다른 모드가 나중에 광물 사전에 넣은 재료
        OreDictionary.registerOre("ingotTestium", Items.BRICK)
        PackRecipes.onLoadComplete()
        assertTrue(PackCraftingDispatcher().matches(inventory, null))
        assertTrue(PackRecipes.crafting().problems.isEmpty())
    }

    @Test
    fun `reloading replaces the recipes`() {
        load("a" to """{"type":"minecraft:crafting_shapeless","ingredients":[{"item":"minecraft:stick"}],"result":{"item":"minecraft:apple"}}""")
        assertFalse(craft(grid(listOf(Items.STICK))).isEmpty)
        File(gameDirectory, "tacz/demo/data/demo/recipes/a.json").delete()
        TACZGunPackRuntimeRegistry.reload(gameDirectory)
        assertTrue(craft(grid(listOf(Items.STICK))).isEmpty)
    }
}
