package com.tacz.legacy.common.config

import java.io.File
import net.minecraftforge.common.config.Configuration
import net.minecraftforge.fml.relauncher.FMLInjectionData
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CompatConfigTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val defaults = CompatConfigValues()

    /** Configuration은 파일 이름을 게임 폴더 기준으로 적는다 */
    @Before
    fun setGameDirectory() {
        FMLInjectionData::class.java.getDeclaredField("minecraftHome").apply { isAccessible = true }.set(null, folder.root)
    }

    private fun load(cfg: Configuration): CompatConfigValues =
        CompatConfigValues().also { values -> ConfigDefinitions.COMPAT.forEach { it.load(cfg, values, defaults) } }

    private fun file(name: String, text: String? = null): File = File(folder.root, name).also { file -> text?.let(file::writeText) }

    @Test
    fun `adaptation basis is read by id and unknown values fall back to the default`() {
        for ((text, expected) in mapOf("gun" to AdaptationBasis.GUN, "GUN_TYPE" to AdaptationBasis.GUN_TYPE, "ammo" to AdaptationBasis.AMMO, "rifle" to AdaptationBasis.AMMO)) {
            val cfg = Configuration(file("$text.cfg", "srparasites {\n    S:AdaptationBasis=$text\n}\n"))
            assertEquals(text, expected, load(cfg).adaptationBasis)
        }
        val cfg = Configuration(file("new.cfg"))
        assertEquals(defaults, load(cfg))
        assertArrayEquals(arrayOf("ammo", "gun_type", "gun"), cfg.getCategory("srparasites")["AdaptationBasis"].validValues)
    }

    @Test
    fun `multi part options are written with their defaults`() {
        val file = file("parts.cfg")
        val cfg = Configuration(file)
        val values = load(cfg)
        assertTrue(values.multiPartHitOnce)
        assertEquals(listOf("srparasites:*"), values.multiPartHitOnceEntityIds)
        assertEquals(5, values.linkedPartEntityIds.size)
        cfg.save()
        assertEquals(values, load(Configuration(file)))
        val changed = load(Configuration(file("changed.cfg", "multi_part {\n    B:MultiPartHitOnce=false\n    S:LinkedPartEntityIds <\n        mymod:worm=getFront\n     >\n}\n")))
        assertFalse(changed.multiPartHitOnce)
        assertEquals(listOf("mymod:worm=getFront"), changed.linkedPartEntityIds)
    }

    @Test
    fun `values written in the old file are moved once`() {
        val oldFile = file(
            "tacz-common.cfg",
            """
            ammo {
                B:DestroyGlass=false
                S:TeleportDodgeEntityIds <
                    mymod:blinker
                 >
                S:VoidDamageEntityIds <
                    mymod:boss
                 >
            }
            """.trimIndent(),
        )
        val old = Configuration(oldFile)
        val compatFile = file("tacz-compat.cfg")
        val compat = Configuration(compatFile)
        LegacyConfigManager.moveOptions(old, ConfigDefinitions.COMPAT_OLD_CATEGORY, compat, ConfigDefinitions.COMPAT)
        val values = load(compat)
        assertEquals(listOf("mymod:blinker"), values.teleportDodgeEntityIds)
        assertEquals(listOf("mymod:boss"), values.voidDamageEntityIds)
        assertEquals(emptyList<String>(), values.pretendMeleeDamageEntityIds)
        assertTrue(old.hasChanged())
        old.save()
        compat.save()

        // 다시 켜도 그대로이고, 옛 파일의 다른 항목은 남는다
        assertEquals(values, load(Configuration(compatFile)))
        val reread = Configuration(oldFile)
        assertFalse(reread.hasKey("ammo", "TeleportDodgeEntityIds"))
        assertFalse(reread.getCategory("ammo")["DestroyGlass"].boolean)
    }

    @Test
    fun `a value already in the new file wins over the old one`() {
        val old = Configuration(file("old.cfg", "ammo {\n    S:VoidDamageEntityIds <\n        mymod:old\n     >\n}\n"))
        val compat = Configuration(file("compat.cfg", "entity_damage {\n    S:VoidDamageEntityIds <\n        mymod:new\n     >\n}\n"))
        LegacyConfigManager.moveOptions(old, ConfigDefinitions.COMPAT_OLD_CATEGORY, compat, ConfigDefinitions.COMPAT)
        assertEquals(listOf("mymod:new"), load(compat).voidDamageEntityIds)
        assertFalse(old.hasKey("ammo", "VoidDamageEntityIds"))
    }
}
