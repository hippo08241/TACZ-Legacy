package com.tacz.legacy.addon

import com.tacz.legacy.client.gui.config.ConfigScreenLayout
import com.tacz.legacy.common.config.BooleanOption
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.config.ServerConfigValues
import java.io.File
import net.minecraftforge.common.config.Configuration
import net.minecraftforge.fml.relauncher.FMLInjectionData
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AddonConfigTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Before
    fun setGameDirectory() {
        FMLInjectionData::class.java.getDeclaredField("minecraftHome").apply { isAccessible = true }.set(null, folder.root)
    }

    @After
    fun tearDown(): Unit = LegacyConfigManager.clearRemoteServerConfig()

    private fun load(cfg: Configuration): AddonConfigValues =
        AddonConfigValues().also { values -> Addons.ALL.forEach { it.load(cfg, values, AddonConfigValues()) } }

    private fun enabledOption(addon: AddonDefinition<*>): BooleanOption<*> = addon.options.first() as BooleanOption<*>

    /** 에드온마다 자기 분류가 있고, 첫 항목은 전체를 끄는 Enabled다 */
    @Test
    fun `every add-on has its own category that starts with an Enabled switch`() {
        assertEquals(Addons.ALL.size, Addons.ALL.map { it.id }.toSet().size)
        for (addon in Addons.ALL) {
            val enabled = enabledOption(addon)
            assertEquals(addon.id, "Enabled", enabled.key)
            assertEquals(addon.id, enabled.category)
            assertTrue(addon.id, addon.options.all { it.category == addon.id || it.category.startsWith("${addon.id}.") })
            assertEquals(addon.id, addon.options.size, addon.options.map { it.category to it.key }.toSet().size)
        }
    }

    @Test
    fun `add-ons are off by default except for the listed ones`() {
        val file = File(folder.root, "tacz-addons.cfg")
        val cfg = Configuration(file)
        load(cfg)
        cfg.save()
        val reread = Configuration(file)
        val on = Addons.ALL.filter { reread.getCategory(it.id)["Enabled"].boolean }.map { it.id }
        assertEquals(ON_BY_DEFAULT, on)
    }

    @Test
    fun `a server sends the options that change the rules`() {
        val local = LegacyConfigManager.addons
        assertFalse(local.ammoBoxBaubles.enabled)
        try {
            local.ammoBoxBaubles.enabled = true
            local.ammoBoxBaubles.slot = "trinket"
            val remote = LegacyConfigManager.decodeServerConfig(LegacyConfigManager.encodeServerConfig())
            local.ammoBoxBaubles.enabled = false
            LegacyConfigManager.applyRemoteServerConfig(remote.server, remote.addons)
            assertTrue(LegacyConfigManager.addons.ammoBoxBaubles.enabled)
            assertEquals("trinket", LegacyConfigManager.addons.ammoBoxBaubles.slot)
            LegacyConfigManager.clearRemoteServerConfig()
            assertFalse(LegacyConfigManager.addons.ammoBoxBaubles.enabled)
        } finally {
            local.ammoBoxBaubles.enabled = false
            local.ammoBoxBaubles.slot = "belt"
        }
    }

    @Test
    fun `add-ons are off on a server that does not know them`() {
        LegacyConfigManager.applyRemoteServerConfig(ServerConfigValues())
        assertFalse(LegacyConfigManager.addons.ammoBoxBaubles.enabled)
    }

    @Test
    fun `every option is translated`() {
        val cfg = Configuration(File(folder.root, "lang.cfg"))
        load(cfg)
        val keys = listOf(ConfigScreenLayout.ADDONS_KEY, "${ConfigScreenLayout.ADDONS_KEY}.tooltip") + Addons.ALL.flatMap { addon ->
            addon.options.map { it.category }.distinct().map(ConfigScreenLayout::addonKey) + "${ConfigScreenLayout.addonKey(addon.id)}.tooltip" +
                addon.options.flatMap { option ->
                    val key = ConfigScreenLayout.addonOptionKey(option)
                    listOf(key, "$key.desc") + cfg.getCategory(option.category)[option.key].validValues.orEmpty().map { "$key.$it" }
                }
        }
        for (language in listOf("en_us", "ko_kr", "zh_cn")) {
            val translated = javaClass.getResourceAsStream("/assets/tacz_addons/lang/$language.lang")!!.bufferedReader().useLines { lines ->
                lines.filter { '=' in it }.map { it.substringBefore('=') }.toSet()
            }
            assertEquals(language, emptyList<String>(), keys.filterNot(translated::contains))
        }
    }

    private companion object {
        val ON_BY_DEFAULT: List<String> = listOf("mob_guns")
    }
}
