package com.tacz.legacy.common.advancement

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.minecraft.advancements.Advancement
import net.minecraft.advancements.AdvancementManager
import net.minecraft.advancements.critereon.ItemPredicate
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.item.ItemStack
import net.minecraft.nbt.JsonToNBT
import net.minecraft.util.JsonUtils
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.util.Properties

class AdvancementConverterTest {
    companion object {
        private val DEFAULT_PACK = File("src/main/resources/assets/tacz/custom/tacz_default_gun/data/tacz/advancements")

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            TACZCriteria.register()
        }
    }

    private val converter = AdvancementConverter(itemExists = { it.namespace == "tacz" || it.path != "missing" })

    private fun json(text: String): JsonObject = JsonParser().parse(text).asJsonObject

    private fun defaultPack(): Map<String, JsonObject> =
        requireNotNull(DEFAULT_PACK.listFiles()).filter { it.extension == "json" }.associate { it.nameWithoutExtension to json(it.readText()) }

    private fun withCriterion(trigger: String, conditions: String) =
        json("""{"criteria": {"a": {"trigger": "$trigger", "conditions": $conditions}}}""")

    /** 图标要用到注册过的物品，这里只检查条件能被 1.12 读取 */
    private fun load(converted: JsonObject): Advancement.Builder {
        converted.remove("display")
        return JsonUtils.gsonDeserialize(AdvancementManager.GSON, converted.toString(), Advancement.Builder::class.java)!!
    }

    @Test
    fun `every default pack advancement except the phantom one loads`() {
        val pack = defaultPack()
        assertEquals(23, pack.size)
        for ((name, source) in pack) {
            if (name == "wings_of_theve") {
                val error = assertThrows(UnsupportedAdvancementException::class.java) { converter.convert(source) }
                assertTrue(error.message, error.message!!.contains("minecraft:phantom"))
            } else {
                assertNotNull(name, load(converter.convert(source)))
            }
        }
    }

    @Test
    fun `titles and descriptions are translated`() {
        for (language in listOf("en_us", "ko_kr")) {
            val lang = Properties().apply { File("src/main/resources/assets/tacz/lang/$language.lang").reader().use(::load) }
            for ((name, source) in defaultPack() - "wings_of_theve") {
                for (part in listOf("title", "description")) {
                    val key = source.getAsJsonObject("display").getAsJsonObject(part).get("translate").asString
                    assertTrue("$language: $name $part", lang.getProperty(key).orEmpty().isNotBlank())
                }
            }
        }
    }

    @Test
    fun `icons keep their nbt and use this mod's ammo box level`() {
        fun icon(name: String) = converter.convert(defaultPack().getValue(name)).getAsJsonObject("display").getAsJsonObject("icon")
        assertEquals(2, JsonToNBT.getTagFromJson(icon("ammo_reserve").get("nbt").asString).getInteger("AmmoLevel"))
        assertEquals("tacz:ak47", JsonToNBT.getTagFromJson(icon("craft_first_gun").get("nbt").asString).getString("GunId"))
        assertEquals("minecraft:elytra", icon("gunship").get("item").asString)
    }

    @Test
    fun `anything that would loosen a condition is rejected`() {
        for ((trigger, conditions) in listOf(
            "minecraft:some_new_trigger" to "{}",
            "minecraft:location" to """{"player": {}}""",
            "minecraft:inventory_changed" to """{"items": [{"tag": "minecraft:planks"}]}""",
            "minecraft:inventory_changed" to """{"items": [{"items": ["minecraft:missing"]}]}""",
            "minecraft:player_killed_entity" to """{"entity": {"type": "#minecraft:raiders"}}""",
            "minecraft:player_killed_entity" to """{"entity": {"flags": {"is_on_fire": true}}}""",
            "minecraft:player_killed_entity" to """{"entity": [{"condition": "minecraft:entity_properties"}]}""",
            "minecraft:item_used_on_block" to """{"location": [{"condition": "minecraft:match_tool"}]}""",
        )) {
            assertThrows("$trigger $conditions", UnsupportedAdvancementException::class.java) { converter.convert(withCriterion(trigger, conditions)) }
        }
    }

    @Test
    fun `pack translations are used when the mod has no such key`() {
        val converter = AdvancementConverter(itemExists = { true }, packText = { if (it == "demo.title") "Demo" else null })
        val display = converter.convert(json("""
            {"display": {"icon": {"item": "minecraft:stick"}, "title": {"translate": "demo.title"}, "description": {"translate": "demo.other"}},
             "criteria": {"a": {"trigger": "minecraft:impossible"}}}
        """)).getAsJsonObject("display")
        assertEquals("Demo", display.getAsJsonObject("title").get("text").asString)
        assertEquals("demo.other", display.getAsJsonObject("description").get("translate").asString)
    }

    @Test
    fun `items predicate checks item count and nbt`() {
        fun predicate(text: String) = ItemPredicate.deserialize(json(text).apply { addProperty("type", "tacz:items") })
        val any = predicate("""{"items": ["minecraft:stick", "minecraft:apple"], "count": {"min": 2}}""")
        assertTrue(any.test(ItemStack(Items.APPLE, 2)))
        assertFalse(any.test(ItemStack(Items.APPLE)))
        assertFalse(any.test(ItemStack(Items.BOW, 2)))
        assertFalse(any.test(ItemStack.EMPTY))
        val nbt = predicate("""{"items": ["minecraft:stick"], "nbt": "{Attachment: {tag: {}}}"}""")
        fun stick(tag: String) = ItemStack(Items.STICK).apply { tagCompound = JsonToNBT.getTagFromJson(tag) }
        assertTrue(nbt.test(stick("""{Attachment: {id: "a", tag: {Id: "b"}}}""")))
        assertFalse(nbt.test(stick("""{Attachment: {id: "a"}}""")))
        assertFalse(nbt.test(ItemStack(Items.STICK)))
        assertEquals(ResourceLocation("tacz", "items"), TACZCriteria.ITEMS_PREDICATE)
    }
}
