package com.tacz.legacy.common.resource

import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaValue

/** 上游 1.2.0-hotfix2 ScriptManager 的行为 */
class GunPackScriptLoaderTest {
    private fun loader(vararg sources: Pair<String, String>) =
        GunPackScriptLoader(sources.associate { (id, source) -> ResourceLocation(id) to source }) { it.set("CONSTANT", LuaValue.valueOf(7)) }

    private fun GunPackScriptLoader.table(id: String): LuaTable? = load(ResourceLocation(id))

    @Test
    fun `scripts require each other regardless of order`() {
        val scripts = loader(
            "tacz:child" to "local base = require('tacz_base') return { base = base, value = base.value + CONSTANT }",
            "tacz:base" to "return { value = 3 }",
        )
        val child = scripts.table("tacz:child")!!
        assertEquals(10, child.get("value").toint())
        assertSame(scripts.table("tacz:base"), child.get("base"))
        assertNull(scripts.table("tacz:missing"))
    }

    @Test
    fun `require only accepts registered gun pack modules`() {
        for (name in listOf("java.lang.Runtime", "java.util.ArrayList", "../../options", "tacz_nothing")) {
            val error = assertThrows(LuaError::class.java) { loader("tacz:a" to "require('$name') return {}").table("tacz:a") }
            assertTrue(error.message, error.message!!.contains("unregistered gun pack module"))
        }
    }

    @Test
    fun `file and java access is removed but standard libraries stay`() {
        val script = loader(
            "tacz:a" to """
                local missing = {}
                for _, name in ipairs({ 'package', 'dofile', 'loadfile', 'load', 'io', 'os', 'luajava', 'debug' }) do
                    if _G[name] ~= nil then missing[#missing + 1] = name end
                end
                return { leaked = table.concat(missing, ','), text = string.format('%d', math.floor(2.5) + bit32.band(6, 2)) }
            """,
        ).table("tacz:a")!!
        assertEquals("", script.get("leaked").tojstring())
        assertEquals("4", script.get("text").tojstring())
    }

    @Test
    fun `loops and ambiguous names are reported`() {
        val loop = loader("tacz:a" to "require('tacz_b') return {}", "tacz:b" to "require('tacz_a') return {}")
        assertThrows(LuaError::class.java) { loop.table("tacz:a") }
        // 失败过的脚本不会重复执行
        assertTrue(assertThrows(LuaError::class.java) { loop.table("tacz:a") }.message!!.contains("previous error"))

        val ambiguous = loader("pack:one_a" to "return {}", "pack_one:a" to "return {}", "tacz:user" to "require('pack_one_a') return {}")
        assertTrue(assertThrows(LuaError::class.java) { ambiguous.table("tacz:user") }.message!!.contains("ambiguous"))
        assertTrue(ambiguous.table("pack:one_a") != null)
    }

    @Test
    fun `a script that is not a table fails to load`() {
        assertThrows(LuaError::class.java) { loader("tacz:a" to "return 1").table("tacz:a") }
    }
}
