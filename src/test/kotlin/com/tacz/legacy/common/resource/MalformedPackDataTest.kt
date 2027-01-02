package com.tacz.legacy.common.resource

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.tacz.legacy.api.item.gun.FireMode
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File

/** 건팩의 JSON이 잘못됐을 때 그 파일만 건너뛰어야 한다: 다른 팩이 사라지거나 총을 쓸 때 예외가 나면 안 된다 */
class MalformedPackDataTest {
    private val defaultPack = File("src/main/resources/assets/tacz/custom/tacz_default_gun")
    private val gunId = ResourceLocation("demo", "gun")
    private val attachmentId = ResourceLocation("demo", "attachment")
    private val dataId = ResourceLocation("demo", "data")
    private val displayId = ResourceLocation("demo", "display")
    private val wrongValues: List<JsonElement> =
        listOf(JsonNull.INSTANCE, JsonPrimitive("Wrong Value!"), JsonPrimitive(true), JsonPrimitive(-1), JsonObject(), JsonArray())

    private fun index(type: String): String = """{"data":"$dataId","type":"$type","display":"$displayId"}"""

    private fun defaultPackFile(path: String): JsonObject = TACZJson.parseObject(File(defaultPack, path).readText())

    /** 모든 항목의 위치. 배열은 첫 번째 값만 본다 */
    private fun paths(element: JsonElement, path: List<Any> = emptyList()): List<List<Any>> = when {
        element.isJsonObject -> element.asJsonObject.entrySet().flatMap { (key, value) -> listOf(path + key) + paths(value, path + key) }
        element.isJsonArray && element.asJsonArray.size() > 0 -> listOf(path + 0) + paths(element.asJsonArray[0], path + 0)
        else -> emptyList()
    }

    private fun replaced(source: JsonObject, path: List<Any>, value: JsonElement): JsonObject {
        val copy = TACZJson.parseObject(source.toString())
        val parent = path.dropLast(1).fold(copy as JsonElement) { element, key ->
            if (key is Int) element.asJsonArray[key] else element.asJsonObject.get(key as String)
        }
        when (val key = path.last()) {
            is Int -> parent.asJsonArray.set(key, value)
            else -> parent.asJsonObject.add(key as String, value)
        }
        return copy
    }

    /** [file]의 값을 하나씩 잘못된 값으로 바꿔 읽고, 걸러지지 않은 것은 [use]에서 예외 없이 쓸 수 있는지 본다 */
    private fun checkEveryValue(file: JsonObject, load: TACZPackAccumulator.(String) -> Unit, use: (TACZRuntimeSnapshot) -> Unit) {
        val failures = ArrayList<String>()
        for (path in paths(file)) {
            for (value in wrongValues) {
                val accumulator = TACZPackAccumulator()
                if (runCatching { accumulator.load(replaced(file, path, value).toString()) }.isFailure) {
                    continue
                }
                runCatching { use(accumulator.build()) }.onFailure { failures += "${path.joinToString(".")}=$value: $it" }
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    private fun useGun(snapshot: TACZRuntimeSnapshot, attachments: List<ResourceLocation> = emptyList()) {
        val gun = snapshot.guns.getValue(gunId)
        for (mode in FireMode.values()) {
            assertNotNull(GunPropertyCache.compute(snapshot, gun.data.raw, gunId, gun.data.combatData, mode, attachments))
        }
        TACZGunPropertyResolver.parseRecoilDefaults(gun.data.raw)
        TACZGunPackPresentation.resolveGunIronZoom(snapshot, gunId)
        TACZGunPackPresentation.resolveGunLaserConfig(snapshot, gunId)
    }

    @Test
    fun `an empty file only skips itself`() {
        for (type in TACZPackEntryType.values()) {
            for (text in listOf("", "null")) {
                val accumulator = TACZPackAccumulator()
                accumulator.accept(TACZPackEntryType.GUN_DATA, dataId, """{"ammo":"demo:ammo"}""")
                accumulator.accept(TACZPackEntryType.GUN_INDEX, gunId, index("rifle"))
                runCatching { accumulator.accept(type, ResourceLocation("demo", "broken"), text) }

                assertEquals("$type \"$text\"", setOf(gunId), accumulator.build().guns.keys)
            }
        }
    }

    @Test
    fun `a null value counts as not written`() {
        val snapshot = TACZPackAccumulator().apply {
            accept(
                TACZPackEntryType.GUN_DATA, dataId,
                """{"ammo":"demo:ammo","bolt":null,"draw_time":null,"fire_mode":["auto",null],"bullet":{"damage":null,"extra_damage":null}}""",
            )
            accept(TACZPackEntryType.GUN_INDEX, gunId, """{"data":"$dataId","type":"rifle","display":"$displayId","name":null,"item_type":null}""")
        }.build()

        val gun = snapshot.guns.getValue(gunId)
        assertEquals("modern_kinetic", gun.index.itemType)
        assertEquals(0.4f, gun.data.combatData.drawTimeS, 0f)
        assertEquals(listOf("auto"), gun.data.combatData.fireModesSet)
        assertEquals(5f, gun.data.combatData.bulletData.damage, 0f)
    }

    @Test
    fun `wrong gun values are found while loading`() {
        for (gun in listOf("ak47", "m4a1", "minigun", "rpg7")) {
            checkEveryValue(defaultPackFile("data/tacz/data/guns/${gun}_data.json"), {
                accept(TACZPackEntryType.GUN_DATA, dataId, it)
                accept(TACZPackEntryType.GUN_INDEX, gunId, index("rifle"))
            }, ::useGun)
        }
    }

    @Test
    fun `wrong attachment values are found while loading`() {
        val files = File(defaultPack, "data/tacz/data/attachments").listFiles().orEmpty().filter { it.extension == "json" }
        for (file in files) {
            checkEveryValue(TACZJson.parseObject(file.readText()), {
                accept(TACZPackEntryType.GUN_DATA, dataId, """{"ammo":"demo:ammo"}""")
                accept(TACZPackEntryType.GUN_INDEX, gunId, index("rifle"))
                accept(TACZPackEntryType.ATTACHMENT_DATA, dataId, it)
                accept(TACZPackEntryType.ATTACHMENT_INDEX, attachmentId, index("scope"))
            }) { snapshot ->
                snapshot.attachments.getValue(attachmentId).data.meleeData
                useGun(snapshot, listOf(attachmentId))
            }
        }
    }

    @Test
    fun `wrong display values do not break the HUD and tooltips`() {
        val gunDisplay = defaultPackFile("assets/tacz/display/guns/m4a1_display.json").apply {
            addProperty("iron_zoom", 1.2f)
            add("laser", TACZJson.parseObject("""{"default_color":"0xFF0000","can_edit":true,"length":20,"width":0.01,"third_person_length":2}"""))
        }
        checkEveryValue(gunDisplay, {
            accept(TACZPackEntryType.GUN_DATA, dataId, """{"ammo":"demo:ammo"}""")
            accept(TACZPackEntryType.GUN_INDEX, gunId, index("rifle"))
            accept(TACZPackEntryType.GUN_DISPLAY, displayId, it)
        }, ::useGun)

        val scopeDisplay = defaultPackFile("assets/tacz/display/attachments/scope_acog_ta31_display.json").apply {
            add("laser", gunDisplay.get("laser"))
        }
        checkEveryValue(scopeDisplay, {
            accept(TACZPackEntryType.ATTACHMENT_DATA, dataId, "{}")
            accept(TACZPackEntryType.ATTACHMENT_INDEX, attachmentId, index("scope"))
            accept(TACZPackEntryType.ATTACHMENT_DISPLAY, displayId, it)
        }) { snapshot ->
            TACZGunPackPresentation.resolveAttachmentZoomLevels(snapshot, attachmentId)
            TACZGunPackPresentation.resolveOpticFeatures(snapshot, attachmentId)
            TACZGunPackPresentation.resolveAttachmentLaserConfig(snapshot, attachmentId)
        }
    }
}
