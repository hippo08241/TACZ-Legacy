package com.tacz.legacy.mixin

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 针对其他模组的混入配置：缺少对方时不能让游戏崩溃，写错名字时也不会有任何提示，所以在这里检查 */
class OptionalMixinConfigTest {
    private val resources = File("src/main/resources")
    private val loader = File("src/main/java/com/tacz/legacy/mixin/compat/LateMixinLoader.java").readText()
    private val configs = resources.listFiles { file -> file.name.matches(Regex("mixins\\.tacz\\.[a-z0-9_]+\\.json")) }.orEmpty().toList()

    @Test
    fun `every optional config is loaded by the late loader and only then`() {
        assertTrue(configs.size >= 3)
        val listed = Regex("\"(mixins\\.tacz\\.[a-z0-9_]+\\.json)\"").findAll(loader).map { it.groupValues[1] }.toSet()
        assertTrue("$listed", listed == configs.map(File::getName).toSet())
    }

    @Test
    fun `optional configs never fail the game and name existing pseudo mixins`() {
        configs.forEach { file ->
            val config: JsonObject = JsonParser().parse(file.readText()).asJsonObject
            assertFalse(file.name, config.get("required").asBoolean)
            val directory = File("src/main/java", config.get("package").asString.replace('.', '/'))
            val names = config.getAsJsonArray("client").map { it.asString }
            assertTrue(file.name, names.isNotEmpty())
            names.forEach { name ->
                val source = File(directory, "$name.java")
                assertTrue("$source", source.isFile)
                assertTrue("$source", source.readText().contains("@Pseudo"))
            }
        }
    }
}
