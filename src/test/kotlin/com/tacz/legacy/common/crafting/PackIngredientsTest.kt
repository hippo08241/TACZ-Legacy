package com.tacz.legacy.common.crafting

import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException
import net.minecraft.init.Blocks
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.item.crafting.Ingredient
import net.minecraft.nbt.JsonToNBT
import net.minecraft.util.ResourceLocation
import net.minecraftforge.common.crafting.JsonContext
import net.minecraftforge.fml.common.registry.ForgeRegistries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class PackIngredientsTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    private fun parse(json: String): Ingredient = PackIngredients.parse(JsonParser().parse(json), JsonContext("demo"))

    private fun missing(json: String): MissingItemException = assertThrows(MissingItemException::class.java) { parse(json) }

    private fun tagged(item: Item, nbt: String?): ItemStack = ItemStack(item).apply { tagCompound = nbt?.let(JsonToNBT::getTagFromJson) }

    @Test
    fun `partial nbt accepts extra data but not a different value`() {
        val ingredient = parse("""{"type":"forge:partial_nbt","item":"minecraft:stick","nbt":{"AmmoId":"demo:round","Level":1}}""")
        assertTrue(ingredient.apply(tagged(Items.STICK, """{AmmoId:"demo:round",Level:1}""")))
        assertTrue(ingredient.apply(tagged(Items.STICK, """{AmmoId:"demo:round",Level:1,Count:30}""")))
        assertFalse(ingredient.apply(tagged(Items.STICK, """{AmmoId:"demo:other",Level:1}""")))
        assertFalse(ingredient.apply(tagged(Items.STICK, """{AmmoId:"demo:round"}""")))
        assertFalse(ingredient.apply(tagged(Items.STICK, null)))
        assertFalse(ingredient.apply(tagged(Items.APPLE, """{AmmoId:"demo:round",Level:1}""")))
        assertFalse(ingredient.apply(ItemStack.EMPTY))
        // 显示用的物品带有要求的 NBT；无序配方不能只按物品编号匹配
        assertEquals("demo:round", ingredient.getMatchingStacks().single().tagCompound!!.getString("AmmoId"))
        assertFalse(ingredient.isSimple)
    }

    @Test
    fun `partial nbt reads several items and string nbt`() {
        val ingredient = parse("""{"type":"forge:partial_nbt","items":["minecraft:stick","minecraft:lime_dye"],"nbt":"{A:1}"}""")
        assertTrue(ingredient.apply(tagged(Items.STICK, "{A:1}")))
        assertTrue(ingredient.apply(ItemStack(Items.DYE, 1, 10).apply { tagCompound = JsonToNBT.getTagFromJson("{A:1,B:2}") }))
        assertFalse(ingredient.apply(ItemStack(Items.DYE, 1, 9).apply { tagCompound = JsonToNBT.getTagFromJson("{A:1}") }))
        assertThrows(JsonSyntaxException::class.java) { parse("""{"type":"forge:partial_nbt","item":"minecraft:stick"}""") }
    }

    @Test
    fun `strict nbt needs exactly the same data`() {
        val ingredient = parse("""{"type":"forge:nbt","item":"minecraft:stick","nbt":{"A":1}}""")
        assertTrue(ingredient.apply(tagged(Items.STICK, "{A:1}")))
        assertFalse(ingredient.apply(tagged(Items.STICK, "{A:1,B:2}")))
    }

    @Test
    fun `a list keeps the nbt requirement of each entry`() {
        val ingredient = parse("""[{"item":"minecraft:apple"},{"type":"forge:partial_nbt","item":"minecraft:stick","nbt":{"A":1}},{"tag":"demo:nothing"}]""")
        assertTrue(ingredient.apply(ItemStack(Items.APPLE)))
        assertTrue(ingredient.apply(tagged(Items.STICK, "{A:1}")))
        assertFalse(ingredient.apply(tagged(Items.STICK, null)))
        assertEquals(2, ingredient.getMatchingStacks().size)
        assertFalse(ingredient.isSimple)
        assertEquals(listOf("#demo:nothing"), missing("""[{"tag":"demo:nothing"},{"item":"minecraft:blue_ice"}]""").materials)
    }

    @Test
    fun `renamed items become the matching 1_12 item and metadata`() {
        fun accepted(name: String, item: Item, meta: Int) {
            val ingredient = parse("""{"item":"minecraft:$name"}""")
            assertTrue(name, ingredient.apply(ItemStack(item, 1, meta)))
            assertFalse("$name accepts every variant", item.hasSubtypes && ingredient.apply(ItemStack(item, 1, if (meta == 0) 1 else 0)))
        }
        accepted("coal", Items.COAL, 0)
        accepted("charcoal", Items.COAL, 1)
        accepted("lime_dye", Items.DYE, 10)
        accepted("bone_meal", Items.DYE, 15)
        accepted("red_wool", Item.getItemFromBlock(Blocks.WOOL), 14)
        accepted("polished_andesite", Item.getItemFromBlock(Blocks.STONE), 6)
        accepted("wither_skeleton_skull", Items.SKULL, 1)
        // 新名字在 1.12 指的是别的物品
        accepted("melon", Item.getItemFromBlock(Blocks.MELON_BLOCK), 0)
        accepted("nether_brick", Items.NETHERBRICK, 0)
        // 带 data 的是 1.12 自己的写法
        assertTrue(parse("""{"item":"minecraft:wool","data":5}""").apply(ItemStack(Blocks.WOOL, 1, 5)))
        assertTrue("worn armor works like in 1.20", parse("""{"item":"minecraft:leather_helmet"}""").apply(ItemStack(Items.LEATHER_HELMET, 1, 20)))
        assertEquals(listOf("minecraft:not_an_item"), missing("""{"item":"minecraft:not_an_item"}""").materials)
        // 只是相近的物品不算同一种，要在设置里写明
        assertEquals(listOf("minecraft:birch_trapdoor"), missing("""{"item":"minecraft:birch_trapdoor"}""").materials)
    }

    @Test
    fun `every new name points to a registered item`() {
        ModernItemNames.names().forEach { name ->
            val id = ResourceLocation("minecraft", name)
            assertNotNull(name, ModernItemNames.renamed(id) ?: ForgeRegistries.ITEMS.getValue(id))
        }
        assertNull("other mods keep their names", ModernItemNames.renamed(ResourceLocation("demo", "charcoal")))
    }

    @Test
    fun `tags are translated to ore names, item lists or substitutes`() {
        assertEquals(listOf("blockIron", "storage_blockIron"), ModernTags.oreNames("forge:storage_blocks/iron"))
        assertEquals("dyeLightBlue", ModernTags.oreNames("forge:dyes/light_blue").first())
        assertEquals("paneGlassRed", ModernTags.oreNames("forge:glass_panes/red").first())
        assertEquals("plateSteel", ModernTags.oreNames("forge:plates/steel").first())
        assertTrue("slimeball" in ModernTags.oreNames("forge:slimeballs"))

        fun items(tag: String) = parse("""{"tag":"$tag"}""").getMatchingStacks().map(ItemStack::getItem).toSet()
        assertEquals(setOf(Item.getItemFromBlock(Blocks.IRON_BLOCK)), items("forge:storage_blocks/iron"))
        assertEquals(setOf(Items.NETHER_STAR), items("forge:nether_stars"))
        assertEquals(setOf(Items.SKULL), items("forge:heads"))
        assertEquals(setOf(Item.getItemFromBlock(Blocks.SOUL_SAND)), items("minecraft:soul_fire_base_blocks"))
        assertTrue(items("minecraft:small_flowers").contains(Item.getItemFromBlock(Blocks.RED_FLOWER)))
        assertEquals("default substitute", setOf(Item.getItemFromBlock(Blocks.REDSTONE_BLOCK)), items("forge:ingots/copper"))
        // 标签和物品名用同一个名字提示，设置里写一次就够
        assertEquals(listOf("minecraft:netherite_block"), missing("""{"tag":"forge:storage_blocks/netherite"}""").materials)
        assertEquals(listOf("#demo:nothing"), missing("""{"tag":"demo:nothing"}""").materials)
    }

    @Test
    fun `results use the same names`() {
        val result = PackIngredients.result(
            JsonParser().parse("""{"item":"minecraft:lime_dye","count":3,"nbt":{"A":1}}""").asJsonObject, JsonContext("demo"),
        )
        assertEquals(Items.DYE, result.item)
        assertEquals(10, result.metadata)
        assertEquals(3, result.count)
        assertEquals(1, result.tagCompound!!.getInteger("A"))
        assertThrows("substitutes are only for ingredients", JsonSyntaxException::class.java) {
            PackIngredients.result(JsonParser().parse("""{"item":"minecraft:copper_ingot"}""").asJsonObject, JsonContext("demo"))
        }
    }
}
