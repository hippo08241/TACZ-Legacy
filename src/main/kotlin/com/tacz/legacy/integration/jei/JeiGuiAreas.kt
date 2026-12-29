package com.tacz.legacy.integration.jei

import com.tacz.legacy.client.gui.CreativePackSidebar
import com.tacz.legacy.client.gui.GunSmithTableScreen
import mezz.jei.api.gui.IAdvancedGuiHandler
import net.minecraft.client.gui.inventory.GuiContainerCreative
import java.awt.Rectangle

/**
 * 告诉 JEI/HEI 哪些地方已被我们的界面占用，物品列表和书签列表会避开这些格子。
 *
 * 正式版 JEI 的物品列表至少留 80 像素宽：制作台界面很宽，窗口较小时剩余空间不够，列表会向左盖住界面。
 */
internal object JeiGuiAreas {
    val handlers: Array<IAdvancedGuiHandler<*>> = arrayOf(SmithTable, CreativeSidebar)

    private object SmithTable : IAdvancedGuiHandler<GunSmithTableScreen> {
        override fun getGuiContainerClass(): Class<GunSmithTableScreen> = GunSmithTableScreen::class.java

        override fun getGuiExtraAreas(screen: GunSmithTableScreen): List<Rectangle> =
            listOf(Rectangle(screen.guiLeft, screen.guiTop, screen.xSize, screen.ySize))
    }

    /** 创造模式物品栏左侧的枪包筛选 */
    private object CreativeSidebar : IAdvancedGuiHandler<GuiContainerCreative> {
        override fun getGuiContainerClass(): Class<GuiContainerCreative> = GuiContainerCreative::class.java

        override fun getGuiExtraAreas(screen: GuiContainerCreative): List<Rectangle> = CreativePackSidebar.occupiedAreas(screen)
    }
}
