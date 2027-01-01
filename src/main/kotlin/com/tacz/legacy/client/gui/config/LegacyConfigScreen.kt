package com.tacz.legacy.client.gui.config

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.addon.Addons
import com.tacz.legacy.common.config.ConfigOption
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.resources.I18n
import net.minecraftforge.common.config.ConfigCategory
import net.minecraftforge.common.config.ConfigElement
import net.minecraftforge.common.config.Configuration
import net.minecraftforge.common.config.Property
import net.minecraftforge.fml.client.config.DummyConfigElement.DummyCategoryElement
import net.minecraftforge.fml.client.config.GuiConfig
import net.minecraftforge.fml.client.config.GuiConfigEntries
import net.minecraftforge.fml.client.config.IConfigElement

/**
 * 游戏内配置界面（对应上游 Alt+T 打开的 Cloth Config 界面）。
 *
 * 1.12.2 使用 Forge 自带的 GuiConfig；分类、顺序、名称与说明见 [ConfigScreenLayout]。
 * 上游界面不显示服务端同步的选项（只能改文件），这里保留在最后一个分类里。
 * 点击“完成”后由 ClientConfigEventHandler 保存到磁盘并重新读取数值。
 */
public class LegacyConfigScreen(parent: GuiScreen?) : GuiConfig(
    parent,
    buildElements(),
    TACZLegacy.MOD_ID,
    false,
    false,
    I18n.format("gui.tacz.config.title"),
) {
    private companion object {
        const val SERVER_FILE: String = "server"
        const val ADDONS_FILE: String = "addons"

        fun buildElements(): List<IConfigElement> {
            val files = LegacyConfigManager.configsForGui().toMap()
            val categories = ConfigScreenLayout.CATEGORIES.mapNotNull { category ->
                val options = category.options.mapNotNull { option ->
                    val source = files[option.file ?: category.file]?.categoryOrNull(option.fileCategory ?: category.fileCategory)
                    source?.get(option.key)?.let { TranslatedElement(it, "${category.langKey}.${option.suffix}") }
                }
                val listed = category.options.mapTo(HashSet(), ConfigScreenLayout.Option::key) + ConfigScreenLayout.HIDDEN
                val portOnly = files[category.file]?.categoryOrNull(category.fileCategory)?.values.orEmpty()
                    .filterNot { it.name in listed }.map(::ConfigElement)
                val extra = if (category.langKey == "config.tacz.client.key") listOf(OpenGunPackFolderEntry.element()) else emptyList()
                (options + portOnly + extra).takeIf { it.isNotEmpty() }?.let {
                    CategoryElement(category.langKey, it)
                }
            }
            val server = files[SERVER_FILE]?.let { cfg ->
                val children = cfg.categoryNames.filter { !cfg.getCategory(it).isChild }.sorted().map { ConfigElement(cfg.getCategory(it)) }
                DummyCategoryElement(SERVER_FILE, "gui.tacz.config.$SERVER_FILE", children)
            }
            return categories + listOfNotNull(files[ADDONS_FILE]?.let(::addonsElement), server)
        }

        /** 附加内容：每种一个子分类，第一项是总开关 */
        private fun addonsElement(cfg: Configuration): IConfigElement = CategoryElement(
            ConfigScreenLayout.ADDONS_KEY,
            Addons.ALL.map { addon ->
                addonElement(cfg, addon.id, addon.options.groupBy { it.category })
            },
        )

        /** 一个分类：自己的选项在前，子分类（名称多一段）在后 */
        private fun addonElement(cfg: Configuration, category: String, options: Map<String, List<ConfigOption<*, *>>>): IConfigElement {
            val own = options[category].orEmpty().map { TranslatedElement(cfg.getCategory(category)[it.key], ConfigScreenLayout.addonOptionKey(it)) }
            val children = options.keys.filter { it.startsWith("$category.") }
                .map { "$category." + it.removePrefix("$category.").substringBefore('.') }.distinct()
            return CategoryElement(ConfigScreenLayout.addonKey(category), own + children.map { addonElement(cfg, it, options) })
        }

        private fun Configuration.categoryOrNull(name: String): ConfigCategory? = if (hasCategory(name)) getCategory(name) else null
    }

    /** 上游的分类没有说明；Forge 会把没有翻译的说明键直接显示出来 */
    private class CategoryElement(langKey: String, children: List<IConfigElement>) :
        DummyCategoryElement(langKey, langKey, children, ConfigCategoryEntry::class.java) {
        override fun getComment(): String = if (I18n.hasKey("$langKey.tooltip")) super.getComment() else ""
    }

    /** 名称与说明取自上游语言键的选项 */
    private class TranslatedElement(property: Property, private val langKey: String) : ConfigElement(property) {
        private val entryClass: Class<out GuiConfigEntries.IConfigEntry>? =
            when {
                property.name == "CrosshairType" -> CrosshairTypeEntry::class.java
                !property.validValues.isNullOrEmpty() -> TranslatedChoiceEntry::class.java
                else -> null
            }

        override fun getLanguageKey(): String = langKey

        override fun getComment(): String = I18n.format("$langKey.desc").replace("\\n", "\n")

        override fun getConfigEntryClass(): Class<out GuiConfigEntries.IConfigEntry>? = entryClass ?: super.getConfigEntryClass()
    }
}
