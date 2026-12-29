package com.tacz.legacy.common.resource

import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraft.world.storage.loot.LootContext
import net.minecraft.world.storage.loot.LootTable
import net.minecraft.world.storage.loot.LootTableManager
import net.minecraftforge.event.LootTableLoadEvent
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Random

class GunPackLootInjectionsTest {
    companion object {
        private lateinit var gameDir: File

        private const val CHEST = """
            {"loot_table":"minecraft:chests/spawn_bonus_chest","pools":[
              {"rolls":{"type":"minecraft:uniform","min":2,"max":2},"entries":[{"type":"minecraft:item","name":"minecraft:diamond",
                "functions":[{"function":"minecraft:set_count","count":{"type":"minecraft:constant","value":3}}]}]},
              {"rolls":1,"entries":[{"type":"minecraft:item","name":"minecraft:netherite_ingot"}]}]}"""

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gameDir = Files.createTempDirectory("tacz-loot").toFile()
            fun write(path: String, text: String) = File(gameDir, "tacz/$path").apply { parentFile.mkdirs() }.writeText(text)
            for (pack in listOf("one", "two")) {
                write("$pack/gunpack.meta.json", """{"namespace":"$pack"}""")
                write("$pack/data/shared/tacz_loot_injectors/chest.json", CHEST)
            }
            // 1.12 不认识的条目类型：只跳过这个文件
            write("one/data/one/tacz_loot_injectors/broken.json", """{"loot_tables":["minecraft:chests/spawn_bonus_chest"],"pools":[{"rolls":1,"entries":[{"type":"minecraft:alternatives"}]}]}""")
            TACZGunPackRuntimeRegistry.clearForTests()
            TACZGunPackRuntimeRegistry.reload(gameDir)
        }

        @JvmStatic
        @AfterClass
        fun tearDown() {
            TACZGunPackRuntimeRegistry.clearForTests()
            gameDir.deleteRecursively()
        }
    }

    private fun generate(tableId: String): List<ItemStack> {
        val manager = LootTableManager(null)
        val table = LootTable(emptyArray())
        GunPackLootInjections.onLootTableLoad(LootTableLoadEvent(ResourceLocation(tableId), table, manager))
        return table.generateLootForPools(Random(1), LootContext(0f, null, manager, null, null, null))
    }

    @Test
    fun `pools of every pack are added with modern number providers and substitutes`() {
        val loot = generate("minecraft:chests/spawn_bonus_chest")
        // 两个枪包各：2 次 × 3 颗钻石、1 个凋灵骷髅头颅（1.12 没有下界合金）
        assertEquals(12, loot.filter { it.item == Items.DIAMOND }.sumOf { it.count })
        val skulls = loot.filter { it.item == Items.SKULL }
        assertEquals(2, skulls.size)
        assertTrue(skulls.all { it.metadata == 1 })
    }

    @Test
    fun `other tables are untouched`() {
        assertTrue(generate("minecraft:chests/simple_dungeon").isEmpty())
    }

    @Test
    fun `targets and pools are required`() {
        val id = ResourceLocation("demo", "x")
        fun parse(text: String) = TACZLootInjectionDefinition.parse(id, JsonParser().parse(text).asJsonObject)
        assertThrows(JsonParseException::class.java) { parse("""{"pools":[]}""") }
        assertThrows(JsonParseException::class.java) { parse("""{"loot_table":"a:b"}""") }
        assertEquals(listOf(ResourceLocation("a:b"), ResourceLocation("c:d")), parse("""{"loot_tables":["a:b","c:d"],"pools":[]}""").lootTables)
    }
}
