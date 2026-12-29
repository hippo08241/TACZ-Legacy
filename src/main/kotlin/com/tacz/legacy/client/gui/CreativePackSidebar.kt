package com.tacz.legacy.client.gui

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.registry.LegacyCreativeTabs
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.mixin.minecraft.client.GuiContainerCreativeAccessor
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Gui
import net.minecraft.client.gui.GuiButton
import net.minecraft.client.gui.inventory.GuiContainerCreative
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.client.resources.I18n
import net.minecraft.creativetab.CreativeTabs
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.client.event.GuiScreenEvent
import net.minecraftforge.fml.client.config.GuiUtils
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.lwjgl.input.Mouse
import java.awt.Rectangle
import java.util.IdentityHashMap

/**
 * 创造模式物品栏左侧的枪包筛选（上游 CreativePackFilters）：在本模组的标签页里只看某个枪包的物品。
 * 只过滤当前界面显示的物品，标签页本身的内容不变。每次打开界面重新开始，不同标签页各自记住选择。
 */
@SideOnly(Side.CLIENT)
internal object CreativePackSidebar {
    @SubscribeEvent
    @JvmStatic
    fun onInit(event: GuiScreenEvent.InitGuiEvent.Post) {
        val screen = event.gui as? GuiContainerCreative ?: return
        val previous = active?.takeIf { it.screen === screen }
        active = Sidebar(screen, previous?.selections ?: IdentityHashMap()).also { event.buttonList.addAll(it.buttons) }
    }

    @SubscribeEvent
    @JvmStatic
    fun onDrawPre(event: GuiScreenEvent.DrawScreenEvent.Pre) {
        sidebarOf(event)?.update()
    }

    @SubscribeEvent
    @JvmStatic
    fun onDrawPost(event: GuiScreenEvent.DrawScreenEvent.Post) {
        sidebarOf(event)?.drawOverlay(event.mouseX, event.mouseY, event.renderPartialTicks)
    }

    @SubscribeEvent
    @JvmStatic
    fun onAction(event: GuiScreenEvent.ActionPerformedEvent.Post) {
        sidebarOf(event)?.onButton(event.button)
    }

    @SubscribeEvent
    @JvmStatic
    fun onMouseInput(event: GuiScreenEvent.MouseInputEvent.Pre) {
        val sidebar = sidebarOf(event) ?: return
        val wheel = Mouse.getEventDWheel()
        val mc = Minecraft.getMinecraft()
        val mouseX = Mouse.getEventX() * event.gui.width / mc.displayWidth
        val mouseY = event.gui.height - Mouse.getEventY() * event.gui.height / mc.displayHeight - 1
        if (wheel != 0 && sidebar.scrollAt(mouseX, mouseY, -Integer.signum(wheel))) {
            event.isCanceled = true
        }
    }

    /** [screen] 上正在显示的筛选按钮所占的位置 */
    fun occupiedAreas(screen: GuiContainerCreative): List<Rectangle> =
        active?.takeIf { it.screen === screen }?.buttons.orEmpty().filter { it.visible }.map { Rectangle(it.x, it.y, it.width, it.height) }

    private var active: Sidebar? = null

    private fun sidebarOf(event: GuiScreenEvent): Sidebar? {
        val sidebar = active ?: return null
        if (event.gui === sidebar.screen) {
            return sidebar
        }
        // 创造模式界面已关闭，不再持有它
        if (Minecraft.getMinecraft().currentScreen !== sidebar.screen) {
            active = null
        }
        return null
    }

    /** 按内容所属的枪包分组，默认枪包在前，其余按出现顺序；保留同一物品的所有 NBT 变体 */
    internal fun groupByPack(items: List<ItemStack>): Map<String, List<ItemStack>> {
        val groups = items.filterNot(ItemStack::isEmpty).groupBy { contentNamespace(it) }
        return groups.entries.sortedBy { if (it.key == TACZLegacy.MOD_ID) 0 else 1 }.associate { it.key to it.value }
    }

    private fun contentNamespace(stack: ItemStack): String {
        LegacyGunSmithingRuntime.resultContentId(stack)?.let { return it.namespace }
        val boxedAmmo = (stack.item as? IAmmoBox)?.getAmmoId(stack)
        if (boxedAmmo != null && boxedAmmo != DefaultAssets.EMPTY_AMMO_ID) {
            return boxedAmmo.namespace
        }
        return stack.item.registryName?.namespace.orEmpty()
    }

    private class Option(
        val namespace: String?,
        val name: String,
        val icon: ItemStack,
        val logo: ResourceLocation?,
        val items: List<ItemStack>,
    )

    private class Sidebar(val screen: GuiContainerCreative, val selections: IdentityHashMap<CreativeTabs, String>) {
        private val packButtons = List(VISIBLE_PACKS + 1) { index ->
            PackButton(this, FIRST_BUTTON_ID + index, screen.guiLeft - 28, screen.guiTop + 11 + SPACING * index)
        }
        private val previousButton = GuiButton(FIRST_BUTTON_ID + 10, screen.guiLeft - 24, screen.guiTop - 3, 20, 12, "▲")
        private val nextButton = GuiButton(FIRST_BUTTON_ID + 11, screen.guiLeft - 24, screen.guiTop + 127, 20, 12, "▼")
        val buttons: List<GuiButton> = packButtons + previousButton + nextButton

        private var currentTab: CreativeTabs? = null
        private var options: List<Option> = emptyList()
        private var shown: List<ItemStack> = emptyList()
        private var scroll = 0

        init {
            hide()
        }

        private val container get() = screen.inventorySlots as GuiContainerCreative.ContainerCreative

        /** 每帧检查标签页或物品列表有没有变（换标签页、重新点同一标签页、改设置都会让原版重新填充列表） */
        fun update() {
            val tab = CreativeTabs.CREATIVE_TAB_ARRAY.getOrNull(screen.selectedTabIndex)
            val enabled = LegacyConfigManager.client.renderCreativePackSidebar
            if (tab == null || !enabled || !LegacyCreativeTabs.isOwnTab(tab)) {
                if (!enabled && currentTab != null) {
                    if (tab === currentTab && isShowingFilteredItems()) {
                        show(options.first().items)
                    }
                    selections.clear()
                }
                hide()
                return
            }
            if (tab === currentTab && isShowingFilteredItems()) {
                return
            }
            if (tab !== currentTab) {
                scroll = 0
            }
            currentTab = tab
            rebuildOptions(container.itemList.toList())
            applyFilter()
        }

        /** 界面里的物品还是上次由这里填进去的那一批 */
        private fun isShowingFilteredItems(): Boolean {
            val list = container.itemList
            return list.size == shown.size && list.indices.all { list[it] === shown[it] }
        }

        private fun rebuildOptions(items: List<ItemStack>) {
            val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
            val all = Option(null, I18n.format("gui.tacz.creative_pack_filter.all"), ItemStack.EMPTY, ALL_PACKS_ICON, items)
            options = listOf(all) + groupByPack(items).map { (namespace, packItems) ->
                val info = snapshot.packInfos[namespace]
                val name = TACZGunPackPresentation.localizedText(snapshot, info?.name)
                val logo = info?.logoTexture(namespace)?.let(TACZClientAssetManager::getTextureLocation)
                Option(namespace, name ?: namespace, packItems.first(), logo, packItems)
            }
            if (options.none { it.namespace == selections[currentTab] }) {
                selections.remove(currentTab)
            }
            scroll = scroll.coerceIn(0, maxScroll)
            updateButtons()
        }

        private fun applyFilter() {
            val selected = selections[currentTab]
            show(options.first { it.namespace == selected }.items)
        }

        private fun show(items: List<ItemStack>) {
            shown = items
            container.itemList.clear()
            container.itemList.addAll(items)
            (screen as GuiContainerCreativeAccessor).`tacz$setCurrentScroll`(0f)
            container.scrollTo(0f)
        }

        private fun hide() {
            currentTab = null
            options = emptyList()
            shown = emptyList()
            packButtons.forEach { it.setOption(null) }
            listOf(previousButton, nextButton).forEach { it.visible = false }
        }

        private val maxScroll: Int get() = (options.size - 1 - VISIBLE_PACKS).coerceAtLeast(0)

        private fun updateButtons() {
            packButtons.forEachIndexed { index, button ->
                button.setOption(options.getOrNull(if (index == 0) 0 else index + scroll))
            }
            listOf(previousButton, nextButton).forEach { it.visible = maxScroll > 0 }
            previousButton.enabled = scroll > 0
            nextButton.enabled = scroll < maxScroll
        }

        private fun scrollPacks(delta: Int) {
            scroll = (scroll + delta).coerceIn(0, maxScroll)
            updateButtons()
        }

        fun scrollAt(mouseX: Int, mouseY: Int, delta: Int): Boolean {
            val left = screen.guiLeft - 28
            val top = screen.guiTop + 11
            if (currentTab == null || mouseX !in left until left + 32 || mouseY !in top until top + SPACING * VISIBLE_PACKS + HEIGHT) {
                return false
            }
            scrollPacks(delta)
            return true
        }

        fun onButton(button: GuiButton) {
            when (button) {
                previousButton -> scrollPacks(-1)
                nextButton -> scrollPacks(1)
                is PackButton -> {
                    val option = button.option ?: return
                    selections[currentTab] = option.namespace
                    applyFilter()
                }
            }
        }

        fun isSelected(option: Option): Boolean = option.namespace == selections[currentTab]

        fun drawOverlay(mouseX: Int, mouseY: Int, partialTicks: Float) {
            if (currentTab == null) {
                return
            }
            val mc = Minecraft.getMinecraft()
            // 1.12 的药水效果列表画在物品栏左侧，会盖住这些按钮，此时再画一次放到上面
            if (mc.player?.activePotionEffects?.isNotEmpty() == true) {
                buttons.forEach { it.drawButton(mc, mouseX, mouseY, partialTicks) }
            }
            val tooltip = when {
                previousButton.visible && previousButton.isMouseOver -> I18n.format("gui.tacz.creative_pack_filter.previous")
                nextButton.visible && nextButton.isMouseOver -> I18n.format("gui.tacz.creative_pack_filter.next")
                else -> packButtons.firstOrNull { it.visible && it.isMouseOver }?.option?.name
            } ?: return
            screen.drawHoveringText(listOf(tooltip), mouseX, mouseY)
            GlStateManager.disableLighting()
        }
    }

    private class PackButton(private val sidebar: Sidebar, id: Int, x: Int, y: Int) : GuiButton(id, x, y, 32, HEIGHT, "") {
        var option: Option? = null
            private set

        fun setOption(option: Option?) {
            this.option = option
            visible = option != null
            enabled = option != null
        }

        override fun drawButton(mc: Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
            val option = option ?: return
            hovered = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
            val selected = sidebar.isSelected(option)
            GlStateManager.disableLighting()
            GlStateManager.color(1f, 1f, 1f, 1f)
            GlStateManager.enableBlend()
            // 配方书的侧边标签：四角和选中时与面板相接的部分保持原样，只平铺中间
            GuiUtils.drawContinuousTexturedBox(
                TAB_TEXTURE, x, y, if (selected) 188 else 153, 2,
                if (selected) 31 else 28, HEIGHT, if (selected) 35 else 30, HEIGHT, 3, zLevel,
            )
            if (option.logo != null) {
                mc.textureManager.bindTexture(option.logo)
                Gui.drawModalRectWithCustomSizedTexture(x + 8, y + 5, 0f, 0f, 16, 16, 16f, 16f)
            } else {
                RenderHelper.enableGUIStandardItemLighting()
                mc.renderItem.renderItemAndEffectIntoGUI(option.icon, x + 8, y + 5)
                RenderHelper.disableStandardItemLighting()
            }
            GlStateManager.color(1f, 1f, 1f, 1f)
        }
    }

    private val TAB_TEXTURE = ResourceLocation("textures/gui/recipe_book.png")
    private val ALL_PACKS_ICON = ResourceLocation(TACZLegacy.MOD_ID, "textures/gui/creative_pack_all.png")
    private const val VISIBLE_PACKS = 3
    private const val HEIGHT = 26
    private const val SPACING = 29

    /** 避开原版与 Forge 在该界面使用的按钮 ID（1、101、102） */
    private const val FIRST_BUTTON_ID = 0x7AC2
}
