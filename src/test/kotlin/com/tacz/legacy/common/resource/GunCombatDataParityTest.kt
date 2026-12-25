package com.tacz.legacy.common.resource

import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

/**
 * gun data 的键名与缺省值要与上游 GunData（@SerializedName 与字段默认值）一致。
 */
class GunCombatDataParityTest {
    private fun parse(json: String): GunCombatData {
        val accumulator = TACZPackAccumulator()
        val id = ResourceLocation("test", "gun")
        accumulator.accept(TACZPackEntryType.GUN_DATA, id, json)
        return accumulator.gunData.getValue(id).combatData
    }

    @Test
    fun `bolt action time is read from bolt_action_time`() {
        val data = parse("""{"bolt": "manual_action", "bolt_action_time": 1.25, "bolt_feed_time": 0.4}""")
        assertEquals(1.25f, data.boltActionTimeS, 0f)
        assertEquals(0.4f, data.boltFeedTimeS, 0f)
    }

    @Test
    fun `bolt action time defaults to zero and ignores script param bolt_time`() {
        val data = parse("""{"bolt": "manual_action", "script_param": {"bolt_time": 0.55}}""")
        assertEquals(0f, data.boltActionTimeS, 0f)
        assertEquals(-1f, data.boltFeedTimeS, 0f)
    }

    @Test
    fun `default pack manual action guns keep their own bolt times`() {
        val gameDir = Files.createTempDirectory("tacz-bolt-parity").toFile()
        try {
            TACZGunPackRuntimeRegistry.clearForTests()
            DefaultGunPackExporter.exportIfNeeded(gameDir)
            // m870 / spas_12 的拉栓由数据脚本按 script_param.bolt_time 处理，顶层值被注释掉
            val expected = mapOf(
                "ai_awp" to 0.9f,
                "m700" to 0.85f,
                "m95" to 1.43f,
                "m107" to 0f,
                "m870" to 0f,
            )
            expected.forEach { (path, seconds) ->
                val data = GunDataAccessor.getGunData(ResourceLocation("tacz", path))!!
                assertEquals(path, BoltType.MANUAL_ACTION, data.boltType)
                assertEquals(path, seconds, data.boltActionTimeS, 0f)
            }
        } finally {
            TACZGunPackRuntimeRegistry.clearForTests()
            gameDir.deleteRecursively()
        }
    }
}
