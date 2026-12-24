package com.tacz.legacy.client.gui.config

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiScreen
import net.minecraftforge.fml.client.IModGuiFactory

/** 让模组列表里的“配置”按钮打开 [LegacyConfigScreen]。 */
public class LegacyGuiFactory : IModGuiFactory {
    override fun initialize(minecraftInstance: Minecraft?): Unit = Unit

    override fun hasConfigGui(): Boolean = true

    override fun createConfigGui(parentScreen: GuiScreen?): GuiScreen = LegacyConfigScreen(parentScreen)

    override fun runtimeGuiCategories(): Set<IModGuiFactory.RuntimeOptionCategoryElement>? = null
}
