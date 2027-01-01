package com.tacz.legacy.addon.npc

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.entity.monster.EntityZombie
import net.minecraft.entity.passive.EntityCow
import net.minecraft.entity.passive.EntityVillager
import net.minecraft.init.Bootstrap
import net.minecraft.inventory.EntityEquipmentSlot
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NpcDataTest {
    private fun resource(path: String): JsonObject =
        JsonParser().parse(javaClass.getResource("/assets/$path")!!.readText()).asJsonObject

    private fun parse(text: String): JsonObject = JsonParser().parse(text).asJsonObject

    @Test
    fun `the default files are complete`() {
        val loadouts = NpcData.parseLoadouts(resource("tacznpcs/defaults/loadouts.json"))
        assertEquals(setOf("illagers", "villagers", "default"), loadouts.keys)
        val factions = NpcData.parseFactions(resource("tacznpcs/defaults/factions.json"))
        for (replacement in NpcData.parseReplacements(resource("tacznpcs/defaults/structures.json"))) {
            assertTrue(replacement.loadout, replacement.loadout in loadouts)
        }
        assertTrue(ResourceLocation("villager_golem") in factions.getValue("villagers"))
        for ((name, loadout) in loadouts) {
            for (skin in loadout.skins) {
                assertNotNull("$name ${skin.texture}", javaClass.getResource("/assets/${skin.texture.replace(':', '/')}"))
            }
            loadout.equipment?.let { assertNotNull(name, javaClass.getResource("/assets/${it.table.namespace}/loot_tables/${it.table.path}.json")) }
        }
    }

    /** 기본 전리품 목록의 총이 모두 기본 팩에 있어야 한다 */
    @Test
    fun `the guns in the loot tables exist in the default pack`() {
        for (table in listOf("illager", "villager")) {
            val guns = Regex("GunId:\\\\\"tacz:(\\w+)").findAll(javaClass.getResource("/assets/tacznpcs/loot_tables/npc/$table.json")!!.readText()).map { it.groupValues[1] }.toList()
            assertTrue(guns.size >= 8)
            for (gun in guns) {
                assertNotNull(gun, javaClass.getResource("/assets/tacz/custom/tacz_default_gun/data/tacz/index/guns/$gun.json"))
            }
        }
    }

    /** 1.20.1 에드온의 파일을 그대로 가져와도 1.12의 이름으로 읽는다 */
    @Test
    fun `files of the original add-on are understood`() {
        val factions = NpcData.parseFactions(parse("""{"a":["minecraft:iron_golem","minecraft:evoker","othermod:evoker"]}"""))
        assertEquals(
            setOf(ResourceLocation("villager_golem"), ResourceLocation("evocation_illager"), ResourceLocation("othermod:evoker")),
            factions["a"],
        )
        val entry = """[{"entities":["minecraft:villager"],"loadout":"villagers","chance":0.05}]"""
        val replacements = NpcData.parseReplacements(
            parse("""{"minecraft:village_plains":$entry,"minecraft:village_taiga":$entry,"minecraft:mansion":$entry,"minecraft:pillager_outpost":$entry,"Temple":$entry}"""),
        )
        // 1.20.1의 여러 마을은 1.12에서 하나이므로 확률이 겹쳐 커지지 않아야 한다
        assertEquals(listOf("Village", "Mansion", "Temple"), replacements.map { it.structure })
    }

    @Test
    fun `loadouts accept single skins and item keys`() {
        val loadout = NpcData.parseLoadouts(
            parse("""{"x":{"primary":"%tacz:ak47","helmet":"minecraft:iron_helmet","skin":{"id":"a:b.png","slim":true},"equipment":{"table":"a:b"}}}"""),
        ).getValue("x")
        assertEquals("%tacz:ak47", loadout.items[EntityEquipmentSlot.MAINHAND])
        assertEquals("minecraft:iron_helmet", loadout.items[EntityEquipmentSlot.HEAD])
        assertNull(loadout.items[EntityEquipmentSlot.OFFHAND])
        assertTrue(loadout.skins.single().slim)
        assertEquals(NpcEquipment.DEFAULT_DROP_CHANCE, loadout.equipment!!.dropChance(EntityEquipmentSlot.MAINHAND))
    }

    @Test
    fun `groups are creature categories or everything else`() {
        Bootstrap.register()
        val world = TestWorld()
        assertTrue(NpcData.isMember(EntityZombie(world), "monster"))
        assertTrue(NpcData.isMember(EntityZombie(world), "MONSTER"))
        assertFalse(NpcData.isMember(EntityCow(world), "monster"))
        assertTrue(NpcData.isMember(EntityCow(world), "creature"))
        // 1.20의 MISC에 해당하는 것: 주민처럼 아무 분류에도 들지 않는 생물
        assertTrue(NpcData.isMember(EntityVillager(world), "misc"))
        assertFalse(NpcData.isMember(EntityZombie(world), "misc"))
        assertFalse(NpcData.isMember(EntityZombie(world), "no such group"))
    }
}
