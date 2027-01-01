package com.tacz.legacy.client.gui.config

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.renderer.crosshair.CrosshairType
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Gui
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.OpenGlHelper
import net.minecraft.client.resources.I18n
import net.minecraftforge.fml.client.config.ConfigGuiType
import net.minecraftforge.fml.client.config.DummyConfigElement
import net.minecraftforge.fml.client.config.GuiConfig
import net.minecraftforge.fml.client.config.GuiConfigEntries
import net.minecraftforge.fml.client.config.GuiSelectString
import net.minecraftforge.fml.client.config.GuiSelectStringEntries.IGuiSelectStringListEntry
import net.minecraftforge.fml.client.config.IConfigElement
import java.io.File

/** 打开 [ConfigCategoryScreen] 的分类按钮。由 GuiConfig 反射创建 */
public class ConfigCategoryEntry(
    owningScreen: GuiConfig,
    owningEntryList: GuiConfigEntries,
    configElement: IConfigElement,
) : GuiConfigEntries.CategoryEntry(owningScreen, owningEntryList, configElement) {
    init {
        // 没有说明的分类不显示提示框（否则 Forge 会写上 "No tooltip defined."）
        if (configElement.comment.isNullOrEmpty()) {
            toolTip.clear()
        }
    }

    override fun buildChildScreen(): GuiScreen = ConfigCategoryScreen(owningScreen, configElement.childElements, name)
}

/**
 * 一个分类的界面：名称靠左、控件靠右（与 Cloth Config 相同）。
 * Forge 默认把名称与控件整体居中，名称较长时左边会超出屏幕。
 */
private class ConfigCategoryScreen(parent: GuiConfig, elements: List<IConfigElement>, name: String) :
    GuiConfig(parent, elements, parent.modID, false, false, parent.title, name) {
    override fun initGui() {
        super.initGui()
        with(entryList) {
            labelX = MARGIN
            resetX = width - MARGIN - SCROLL_BAR_WIDTH - RESET_BUTTONS_WIDTH
            val controlRight = resetX - GAP
            controlX = (labelX + maxLabelTextWidth + GAP).coerceIn(controlRight - MAX_CONTROL_WIDTH, controlRight - MIN_CONTROL_WIDTH)
            controlWidth = controlRight - controlX
            scrollBarX = width - SCROLL_BAR_WIDTH
        }
    }

    private companion object {
        const val MARGIN: Int = 10
        const val GAP: Int = 5
        const val SCROLL_BAR_WIDTH: Int = 6
        const val RESET_BUTTONS_WIDTH: Int = 40
        const val MIN_CONTROL_WIDTH: Int = 70
        const val MAX_CONTROL_WIDTH: Int = 150
    }
}

private val CROSSHAIR_NAMES: Map<Any, String> = CrosshairType.values().associate { it.name to it.name }

private fun drawCrosshair(type: Any, x: Int, y: Int, size: Int) {
    val mc = Minecraft.getMinecraft()
    mc.textureManager.bindTexture(CrosshairType.getTextureLocation(CrosshairType.fromConfig(type.toString())))
    GlStateManager.color(1f, 1f, 1f, 1f)
    GlStateManager.enableBlend()
    Gui.drawModalRectWithCustomSizedTexture(x, y, 0f, 0f, size, size, size.toFloat(), size.toFloat())
}

/** 准星样式：打开列表选择，按钮与列表里都带图案（上游 CrosshairDropdown）。由 GuiConfig 反射创建 */
public class CrosshairTypeEntry(
    owningScreen: GuiConfig,
    owningEntryList: GuiConfigEntries,
    configElement: IConfigElement,
) : GuiConfigEntries.SelectValueEntry(owningScreen, owningEntryList, configElement, CROSSHAIR_NAMES) {
    override fun valueButtonPressed(slotIndex: Int) {
        mc.displayGuiScreen(CrosshairSelectScreen(owningScreen, configElement, slotIndex, currentValue, enabled()))
    }

    override fun drawEntry(
        slotIndex: Int, x: Int, y: Int, listWidth: Int, slotHeight: Int, mouseX: Int, mouseY: Int, isSelected: Boolean, partial: Float,
    ) {
        super.drawEntry(slotIndex, x, y, listWidth, slotHeight, mouseX, mouseY, isSelected, partial)
        drawCrosshair(currentValue, btnValue.x + btnValue.width - 18, btnValue.y + 1, 16)
    }
}

private class CrosshairSelectScreen(parent: GuiScreen, element: IConfigElement, slotIndex: Int, current: Any, enabled: Boolean) :
    GuiSelectString(parent, element, slotIndex, CROSSHAIR_NAMES, current, enabled) {
    override fun initGui() {
        super.initGui()
        entryList.listEntries = entryList.listEntries.mapTo(ArrayList(), ::IconEntry)
    }

    private class IconEntry(private val entry: IGuiSelectStringListEntry) : IGuiSelectStringListEntry by entry {
        override fun drawEntry(
            slotIndex: Int, x: Int, y: Int, listWidth: Int, slotHeight: Int, mouseX: Int, mouseY: Int, isSelected: Boolean, partial: Float,
        ) {
            drawCrosshair(entry.value, x - 14, y - 1, 10)
            entry.drawEntry(slotIndex, x, y, listWidth, slotHeight, mouseX, mouseY, isSelected, partial)
        }
    }
}

/** 从固定的几个值中选一个：按钮与选择列表显示译名（`<选项的语言键>.<值>`），配置文件里仍是原来的值。由 GuiConfig 反射创建 */
public class TranslatedChoiceEntry(
    owningScreen: GuiConfig,
    owningEntryList: GuiConfigEntries,
    configElement: IConfigElement,
) : GuiConfigEntries.SelectValueEntry(
    owningScreen, owningEntryList, configElement,
    configElement.validValues.associateTo(LinkedHashMap<Any, String>()) { it to name(configElement, it) },
) {
    override fun updateValueButtonText() {
        btnValue.displayString = name(configElement, currentValue)
    }

    private companion object {
        fun name(element: IConfigElement, value: Any): String = I18n.format("${element.languageKey}.$value")
    }
}

/** “打开枪包文件夹”按钮（上游 OpenGunPackDirEntry）。由 GuiConfig 反射创建 */
public class OpenGunPackFolderEntry(
    owningScreen: GuiConfig,
    owningEntryList: GuiConfigEntries,
    configElement: IConfigElement,
) : GuiConfigEntries.ButtonEntry(owningScreen, owningEntryList, configElement) {
    init {
        updateValueButtonText()
    }

    /** 只有一个按钮：不画名称、撤销与恢复默认 */
    override fun drawEntry(
        slotIndex: Int, x: Int, y: Int, listWidth: Int, slotHeight: Int, mouseX: Int, mouseY: Int, isSelected: Boolean, partial: Float,
    ) {
        btnValue.x = owningEntryList.controlX
        btnValue.y = y
        btnValue.width = owningEntryList.controlWidth
        btnValue.drawButton(mc, mouseX, mouseY, partial)
    }

    override fun updateValueButtonText() {
        btnValue.displayString = I18n.format(LANG_KEY)
    }

    override fun valueButtonPressed(slotIndex: Int) {
        val gameDirectory = LegacyConfigManager.getGameDirectory() ?: return
        OpenGlHelper.openFile(File(gameDirectory, TACZLegacy.MOD_ID))
    }

    override fun isDefault(): Boolean = true

    override fun setToDefault(): Unit = Unit

    override fun isChanged(): Boolean = false

    override fun undoChanges(): Unit = Unit

    override fun saveConfigElement(): Boolean = false

    override fun getCurrentValue(): Any = ""

    override fun getCurrentValues(): Array<Any> = arrayOf("")

    internal companion object {
        private const val LANG_KEY: String = "config.tacz.open_gunpack_folder"

        fun element(): IConfigElement =
            DummyConfigElement("OpenGunPackFolder", "", ConfigGuiType.STRING, LANG_KEY).setConfigEntryClass(OpenGunPackFolderEntry::class.java)
    }
}
