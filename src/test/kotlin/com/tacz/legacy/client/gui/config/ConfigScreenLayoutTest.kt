package com.tacz.legacy.client.gui.config

import com.tacz.legacy.common.config.ConfigDefinitions
import org.junit.Assert.assertEquals
import org.junit.Test

class ConfigScreenLayoutTest {
    private val definitions = mapOf(
        "preload" to ConfigDefinitions.PRELOAD,
        "common" to ConfigDefinitions.COMMON,
        "compat" to ConfigDefinitions.COMPAT,
        "client" to ConfigDefinitions.CLIENT,
    )

    private val english: Set<String> = javaClass.getResourceAsStream("/assets/tacz/lang/en_us.lang")!!.bufferedReader().useLines { lines ->
        lines.filter { '=' in it }.map { it.substringBefore('=') }.toSet()
    }

    @Test
    fun `every listed option exists in the config files`() {
        val missing = ConfigScreenLayout.CATEGORIES.flatMap { category ->
            category.options.filter { option ->
                val file = definitions.getValue(option.file ?: category.file)
                file.none { it.key == option.key && it.category == (option.fileCategory ?: category.fileCategory) }
            }
        }
        assertEquals(emptyList<ConfigScreenLayout.Option>(), missing)
    }

    @Test
    fun `every listed option has a translated name and description`() {
        val keys = ConfigScreenLayout.CATEGORIES.flatMap { category ->
            listOf(category.langKey) + category.options.flatMap { listOf("${category.langKey}.${it.suffix}", "${category.langKey}.${it.suffix}.desc") }
        } + "config.tacz.open_gunpack_folder"
        assertEquals(emptyList<String>(), keys.filterNot(english::contains))
    }
}
