package com.tacz.legacy.client.gui.config

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.resources.I18n
import net.minecraftforge.common.config.ConfigElement
import net.minecraftforge.fml.client.config.DummyConfigElement.DummyCategoryElement
import net.minecraftforge.fml.client.config.GuiConfig
import net.minecraftforge.fml.client.config.IConfigElement

/**
 * 游戏内配置界面（对应上游 Alt+T 打开的 Cloth Config 界面）。
 * 1.12.2 直接使用 Forge 自带的 GuiConfig：按配置文件（客户端/通用/服务端）分组，每组下列出各分类。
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
        fun buildElements(): List<IConfigElement> = LegacyConfigManager.configsForGui().mapNotNull { (fileKey, cfg) ->
            val children: List<IConfigElement> = cfg.categoryNames
                .filter { !cfg.getCategory(it).isChild }
                .sorted()
                .map { ConfigElement(cfg.getCategory(it)) }
            if (children.isEmpty()) {
                null
            } else {
                DummyCategoryElement(fileKey, "gui.tacz.config.$fileKey", children)
            }
        }
    }
}
