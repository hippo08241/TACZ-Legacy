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
    fun `missing timing and capacity fields fall back to upstream GunData defaults`() {
        val data = parse("""{"ammo": "tacz:9mm"}""")
        assertEquals(0.4f, data.drawTimeS, 0f)
        assertEquals(0.4f, data.putAwayTimeS, 0f)
        assertEquals(0.2f, data.sprintTimeS, 0f)
        assertEquals(0.2f, data.aimTimeS, 0f)
        assertEquals(300, data.roundsPerMinute)
        assertEquals(30, data.ammoAmount)
        assertEquals(2.0f, data.reloadFeedingTimeS, 0f)
        assertEquals(2.5f, data.emptyReloadFeedingTimeS, 0f)
        assertEquals(2.0f, data.reloadFinishingTimeS, 0f)
        assertEquals(2.5f, data.emptyReloadFinishingTimeS, 0f)
    }

    @Test
    fun `partial reload blocks fill each missing time independently`() {
        val data = parse("""{"reload": {"feed": {"empty": 3.0}, "cooldown": {"tactical": 1.0}}}""")
        assertEquals(2.0f, data.reloadFeedingTimeS, 0f)
        assertEquals(3.0f, data.emptyReloadFeedingTimeS, 0f)
        assertEquals(1.0f, data.reloadFinishingTimeS, 0f)
        assertEquals(2.5f, data.emptyReloadFinishingTimeS, 0f)
    }

    @Test
    fun `bullet ignite accepts upstream boolean and object forms`() {
        val both = parse("""{"bullet": {"ignite": true}}""").bulletData
        assertEquals(true, both.igniteEntity)
        assertEquals(true, both.igniteBlock)

        val entityOnly = parse("""{"bullet": {"ignite": {"entity": true}}}""").bulletData
        assertEquals(true, entityOnly.igniteEntity)
        assertEquals(false, entityOnly.igniteBlock)

        val none = parse("""{"bullet": {"damage": 4}}""").bulletData
        assertEquals(false, none.igniteEntity)
        assertEquals(false, none.igniteBlock)
    }

    @Test
    fun `melee fields fall back to upstream defaults`() {
        val melee = parse("""{"melee": {"default": {}}}""").meleeData!!
        assertEquals(1.0f, melee.cooldown, 0f)
        val default = melee.defaultMeleeData!!
        assertEquals("melee_push", default.animationType)
        assertEquals(0.1f, default.prepTime, 0f)
        assertEquals(0.0f, default.cooldown, 0f)
        assertEquals(0.0f, default.damage, 0f)
        assertEquals(1.0f, default.distance, 0f)
        assertEquals(30.0f, default.rangeAngle, 0f)
        assertEquals(0.2f, default.knockback, 0f)

        val accumulator = TACZPackAccumulator()
        val id = ResourceLocation("test", "bayonet")
        accumulator.accept(TACZPackEntryType.ATTACHMENT_DATA, id, """{"melee": {"damage": 6}}""")
        val attachmentMelee = accumulator.attachmentData.getValue(id).meleeData!!
        assertEquals(6.0f, attachmentMelee.damage, 0f)
        assertEquals(0.1f, attachmentMelee.prepTime, 0f)
        assertEquals(1.0f, attachmentMelee.distance, 0f)
        assertEquals(30.0f, attachmentMelee.rangeAngle, 0f)
    }

    @Test
    fun `missing inaccuracy states use upstream default table per state`() {
        val raw = TACZJson.parseObject("""{"inaccuracy": {"stand": 2.0, "aim": 0.5}}""")
        val defaults = TACZGunPropertyResolver.parseInaccuracyDefaults(raw, TACZGunPropertyResolver.FireModeAdjust())
        assertEquals(2.0f, defaults.getValue("stand"), 0f)
        assertEquals(5.75f, defaults.getValue("move"), 0f)
        assertEquals(3.5f, defaults.getValue("sneak"), 0f)
        assertEquals(2.5f, defaults.getValue("lie"), 0f)
        assertEquals(0.5f, defaults.getValue("aim"), 0f)
    }

    @Test
    fun `hipfire inaccuracy modifier only affects standing and moving`() {
        val modifiers = listOf(
            mapOf("default" to com.tacz.legacy.api.modifier.Modifier(addend = -1.0)),
            mapOf("aim" to com.tacz.legacy.api.modifier.Modifier(addend = 0.5)),
        )
        val defaults = mapOf("stand" to 5f, "move" to 6f, "sneak" to 4f, "lie" to 3f, "aim" to 1f)
        val result = TACZAttachmentModifierRegistry.evalInaccuracy(modifiers, defaults)
        assertEquals(4f, result.getValue("stand"), 1e-6f)
        assertEquals(5f, result.getValue("move"), 1e-6f)
        assertEquals(4f, result.getValue("sneak"), 1e-6f)
        assertEquals(3f, result.getValue("lie"), 1e-6f)
        assertEquals(1.5f, result.getValue("aim"), 1e-6f)
    }

    @Test
    fun `inventory cooling per tick is read from heat data`() {
        assertEquals(3.25f, parse("""{"heat": {"max": 500, "inventory_cooling_per_tick": 3.25}}""").heatInventoryCoolingPerTick, 0f)
        // 上游默认 0（关闭）
        assertEquals(0f, parse("""{"heat": {"max": 500}}""").heatInventoryCoolingPerTick, 0f)
    }

    @Test
    fun `recoil magnitude uses the earliest keyframe after sorting`() {
        val raw = TACZJson.parseObject(
            """{"recoil": {"pitch": [{"time": 0.3, "value": [9, 9]}, {"time": 0, "value": [1, 2]}], "yaw": [{"time": 0, "value": [-0.5, 0.25]}]}}""",
        )
        val (pitch, yaw) = TACZGunPropertyResolver.parseRecoilDefaults(raw)
        assertEquals(2.0f, pitch, 0f)
        assertEquals(0.5f, yaw, 0f)
    }

    @Test
    fun `default pack manual action guns keep their own bolt times`() {
        val gameDir = Files.createTempDirectory("tacz-bolt-parity").toFile()
        try {
            TACZGunPackRuntimeRegistry.clearForTests()
            DefaultGunPackExporter.exportIfNeeded(gameDir)
            // 枪包 1.1.8 的数值；m870 的拉栓由数据脚本按 script_param.bolt_time 处理，顶层值被注释掉
            val expected = mapOf(
                "ai_awp" to 0.9f,
                "m700" to 0.75f,
                "m95" to 1.43f,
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
