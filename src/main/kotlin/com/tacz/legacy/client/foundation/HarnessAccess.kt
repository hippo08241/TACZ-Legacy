package com.tacz.legacy.client.foundation

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiButton
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.gui.inventory.GuiContainerCreative
import net.minecraft.client.network.NetworkPlayerInfo
import net.minecraft.client.settings.KeyBinding
import net.minecraft.creativetab.CreativeTabs
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.relauncher.ReflectionHelper
import com.mojang.authlib.minecraft.MinecraftProfileTexture

/** 测试场景用到的非公开成员；开发环境（MCP 名称）与发布后的游戏（SRG 名称）都能用 */
internal object HarnessAccess {
    private val INT: Class<*> = Int::class.javaPrimitiveType!!

    fun click(screen: GuiScreen, x: Int, y: Int, button: Int = 0) {
        ReflectionHelper.findMethod(GuiScreen::class.java, "mouseClicked", "func_73864_a", INT, INT, INT).invoke(screen, x, y, button)
    }

    fun press(screen: GuiScreen, button: GuiButton) {
        ReflectionHelper.findMethod(GuiScreen::class.java, "actionPerformed", "func_146284_a", GuiButton::class.java).invoke(screen, button)
    }

    fun buttons(screen: GuiScreen): List<GuiButton> =
        ReflectionHelper.getPrivateValue(GuiScreen::class.java, screen, "buttonList", "field_146292_n")

    fun openCreative(label: String): GuiContainerCreative {
        val mc = Minecraft.getMinecraft()
        val screen = GuiContainerCreative(mc.player)
        mc.displayGuiScreen(screen)
        val tab = CreativeTabs.CREATIVE_TAB_ARRAY.first {
            ReflectionHelper.getPrivateValue<String, CreativeTabs>(CreativeTabs::class.java, it, "tabLabel", "field_78034_o") == label
        }
        ReflectionHelper.findMethod(GuiContainerCreative::class.java, "setCurrentCreativeTab", "func_147050_b", CreativeTabs::class.java).invoke(screen, tab)
        return screen
    }

    /** 直接累加一次按下计数，不经过修饰键判断 */
    fun pressKey(key: KeyBinding): Unit = ReflectionHelper.setPrivateValue(KeyBinding::class.java, key, 1, "pressTime", "field_151474_i")

    fun setSkin(info: NetworkPlayerInfo, type: String, texture: ResourceLocation) {
        ReflectionHelper.setPrivateValue(NetworkPlayerInfo::class.java, info, type, "skinType", "field_178863_g")
        ReflectionHelper.getPrivateValue<MutableMap<MinecraftProfileTexture.Type, ResourceLocation>, NetworkPlayerInfo>(
            NetworkPlayerInfo::class.java, info, "playerTextures", "field_187107_a",
        )[MinecraftProfileTexture.Type.SKIN] = texture
    }
}
