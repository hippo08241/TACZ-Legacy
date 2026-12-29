package com.tacz.legacy.client.gui

import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.foundation.TACZAsciiFontHelper
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithIngredient
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithRecipe
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithTab
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.inventory.GunSmithTableContainer
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessageGunSmithCraft
import com.tacz.legacy.common.registry.LegacyCreativeTabs
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZPackInfo
import net.minecraft.client.gui.GuiButton
import net.minecraft.client.gui.GuiConfirmOpenLink
import net.minecraft.client.gui.inventory.GuiContainer
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.client.renderer.block.model.ItemCameraTransforms
import net.minecraft.client.renderer.texture.TextureMap
import net.minecraft.client.resources.I18n
import net.minecraft.client.util.ITooltipFlag
import net.minecraft.entity.player.InventoryPlayer
import net.minecraft.item.ItemStack
import net.minecraftforge.oredict.OreDictionary
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.client.config.GuiUtils
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.lwjgl.input.Keyboard
import org.lwjgl.input.Mouse
import java.awt.Desktop
import java.net.URI

@SideOnly(Side.CLIENT)
internal class GunSmithTableScreen(
    private val menu: GunSmithTableContainer,
    playerInventory: InventoryPlayer,
) : GuiContainer(menu) {
    private val blockId: ResourceLocation = menu.blockId
    private var typePage: Int = 0
    private var selectedType: ResourceLocation? = null
    private var selectedRecipeList: List<LegacyGunSmithRecipe> = emptyList()
    private var indexPage: Int = 0
    private var selectedRecipe: LegacyGunSmithRecipe? = null
    private var ingredientCounts: MutableMap<Int, Int> = linkedMapOf()

    private var previewScale: Int = 70
    private var filterPanelVisible: Boolean = false
    private var autoByHandFilterApplied: Boolean = false
    private var pendingUrl: String? = null
    private var visibleTabs: List<LegacyGunSmithTab> = emptyList()

    /** “按手持物品筛选”没有结果时的提示；为空表示正常显示 */
    private var emptyByHandHint: List<String> = emptyList()
    private var emptyByHandHintY: Int = 0

    private lateinit var filterList: GunPackFilterList
    private val tabButtons: MutableList<TabButton> = mutableListOf()
    private val resultButtons: MutableList<ResultButton> = mutableListOf()

    init {
        xSize = 344
        ySize = 186
    }

    override fun initGui() {
        if (handlingClick) {
            pendingInit = true
            return
        }
        super.initGui()
        Keyboard.enableRepeatEvents(true)
        if (!this::filterList.isInitialized) {
            filterList = GunPackFilterList(fontRenderer) {
                typePage = 0
                indexPage = 0
                refreshRecipeState()
                rebuildWidgets()
            }
        }
        filterList.setPosition(guiLeft, guiTop)
        filterList.setPacks(LegacyGunSmithingRuntime.recipeNamespacesForBlock(blockId).associateWith(::namespaceDisplayName))
        if (!autoByHandFilterApplied) {
            autoByHandFilterApplied = true
            if (LegacyConfigManager.client.autoSelectGunSmithTableFilter) {
                filterList.setByHand(LegacyGunSmithingRuntime.canFilterByHeldItem(heldStack()))
            }
        }
        refreshRecipeState()
        rebuildWidgets()
        menu.requestedRecipe?.let { recipeId ->
            menu.requestedRecipe = null
            selectRecipe(recipeId)
        }
    }

    private fun heldStack(): ItemStack = mc.player?.heldItemMainhand ?: ItemStack.EMPTY

    override fun onGuiClosed() {
        Keyboard.enableRepeatEvents(false)
        super.onGuiClosed()
    }

    override fun updateScreen() {
        super.updateScreen()
        filterList.tick()
        updateIngredientCounts()
    }

    override fun handleMouseInput() {
        super.handleMouseInput()
        val wheel = Mouse.getEventDWheel()
        if (wheel == 0) {
            return
        }
        val mouseX = Mouse.getEventX() * width / mc.displayWidth
        val mouseY = height - Mouse.getEventY() * height / mc.displayHeight - 1
        if (isInsideResultArea(mouseX, mouseY)) {
            scrollResults(wheel)
        } else if (filterPanelVisible && filterList.contains(mouseX, mouseY)) {
            filterList.mouseScrolled(wheel)
        }
    }

    override fun keyTyped(typedChar: Char, keyCode: Int) {
        if (filterPanelVisible && filterList.keyTyped(typedChar, keyCode)) {
            return
        }
        super.keyTyped(typedChar, keyCode)
    }

    override fun mouseClicked(mouseX: Int, mouseY: Int, mouseButton: Int) {
        if (filterPanelVisible && filterList.mouseClicked(mouseX, mouseY, mouseButton)) {
            return
        }
        // 原版 GuiScreen.mouseClicked 在 actionPerformed 后不会 break，若在点击过程中重建按钮，
        // 同一位置新生成的按钮（例如“下一页”）会被同一次点击再次触发，导致直接翻到最后一页。
        // 因此点击期间推迟重建，等遍历结束后再统一执行。
        handlingClick = true
        try {
            super.mouseClicked(mouseX, mouseY, mouseButton)
        } finally {
            handlingClick = false
        }
        flushPendingRebuild()
    }

    override fun mouseClickMove(mouseX: Int, mouseY: Int, clickedMouseButton: Int, timeSinceLastClick: Long) {
        filterList.mouseDragged(mouseY)
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick)
    }

    override fun mouseReleased(mouseX: Int, mouseY: Int, state: Int) {
        filterList.mouseReleased()
        super.mouseReleased(mouseX, mouseY, state)
    }

    private var handlingClick: Boolean = false
    private var pendingInit: Boolean = false
    private var pendingRebuild: Boolean = false

    private fun flushPendingRebuild() {
        if (pendingInit) {
            pendingInit = false
            pendingRebuild = false
            initGui()
        } else if (pendingRebuild) {
            pendingRebuild = false
            rebuildWidgets()
        }
    }

    override fun actionPerformed(button: GuiButton) {
        when {
            button.id == BUTTON_FILTER -> {
                filterPanelVisible = !filterPanelVisible
                filterList.unfocus()
                rebuildWidgets()
            }
            button.id == BUTTON_CRAFT -> tryCraft()
            button.id == BUTTON_REFIT -> openRefitScreenFromWorkbench()
            button.id == BUTTON_TYPE_PREV -> {
                if (typePage > 0) {
                    typePage--
                    rebuildWidgets()
                }
            }
            button.id == BUTTON_TYPE_NEXT -> {
                val maxPage = ((visibleTabs.size - 1).coerceAtLeast(0)) / TABS_PER_PAGE
                if (typePage < maxPage) {
                    typePage++
                    rebuildWidgets()
                }
            }
            button.id == BUTTON_RESULT_PREV -> {
                if (indexPage > 0) {
                    indexPage--
                    rebuildWidgets()
                }
            }
            button.id == BUTTON_RESULT_NEXT -> {
                val maxPage = ((selectedRecipeList.size - 1).coerceAtLeast(0)) / RESULTS_PER_PAGE
                if (indexPage < maxPage) {
                    indexPage++
                    rebuildWidgets()
                }
            }
            button.id == BUTTON_SCALE_UP -> previewScale = (previewScale + 20).coerceAtMost(200)
            button.id == BUTTON_SCALE_DOWN -> previewScale = (previewScale - 20).coerceAtLeast(10)
            button.id == BUTTON_SCALE_RESET -> previewScale = 70
            button.id == BUTTON_CLEAR_HAND_FILTER -> {
                filterList.setByHand(false)
                typePage = 0
                indexPage = 0
                refreshRecipeState()
                rebuildWidgets()
            }
            button.id == BUTTON_URL -> openSelectedPackUrl()
            button.id in BUTTON_TAB_BASE until BUTTON_RESULT_BASE -> {
                val index = button.id - BUTTON_TAB_BASE + typePage * TABS_PER_PAGE
                val tab = visibleTabs.getOrNull(index) ?: return
                selectedType = tab.id
                indexPage = 0
                selectedRecipe = null
                refreshRecipeState()
                rebuildWidgets()
            }
            button.id in BUTTON_RESULT_BASE until BUTTON_RESULT_BASE + RESULTS_PER_PAGE -> {
                val index = button.id - BUTTON_RESULT_BASE + indexPage * RESULTS_PER_PAGE
                val recipe = selectedRecipeList.getOrNull(index) ?: return
                selectedRecipe = recipe
                updateIngredientCounts()
                rebuildWidgets()
            }
        }
    }

    override fun confirmClicked(result: Boolean, id: Int) {
        if (id == URL_CONFIRM_ID) {
            val url = pendingUrl
            pendingUrl = null
            if (result && !url.isNullOrBlank()) {
                runCatching { Desktop.getDesktop().browse(URI(url)) }
                    .onFailure { throwable -> TACZLegacy.logger.warn("Failed to open pack url {}", url, throwable) }
            }
            mc.displayGuiScreen(this)
            return
        }
        super.confirmClicked(result, id)
    }

    override fun drawScreen(mouseX: Int, mouseY: Int, partialTicks: Float) {
        drawDefaultBackground()
        super.drawScreen(mouseX, mouseY, partialTicks)
        renderHoveredTooltips(mouseX, mouseY)
    }

    override fun drawGuiContainerBackgroundLayer(partialTicks: Float, mouseX: Int, mouseY: Int) {
        GlStateManager.color(1f, 1f, 1f, 1f)
        mc.textureManager.bindTexture(SIDE_TEXTURE)
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, 134, 187)
        mc.textureManager.bindTexture(TEXTURE)
        if (emptyByHandHint.isEmpty()) {
            drawTexturedModalRect(guiLeft + 136, guiTop + 27, 0, 0, 208, 160)
        } else {
            // 把材料面板的边框拉伸成一整块，中间没有分隔线（上游 blitNineSliced）
            GuiUtils.drawContinuousTexturedBox(TEXTURE, guiLeft + 136, guiTop, 112, 19, 208, 187, 96, 107, 4, zLevel)
        }

        if (filterPanelVisible) {
            filterList.draw()
        } else {
            renderPreviewItem()
            renderPackInfo()
        }
        renderIngredients()
    }

    override fun drawGuiContainerForegroundLayer(mouseX: Int, mouseY: Int) {
        if (!filterPanelVisible) {
            drawCenteredText(I18n.format("gui.tacz.gun_smith_table.preview"), 108, 5, TITLE_COLOR)
        }
        if (emptyByHandHint.isNotEmpty()) {
            emptyByHandHint.forEachIndexed { index, line ->
                drawCenteredText(line, 240, emptyByHandHintY + index * HINT_LINE_HEIGHT, 0x444444)
            }
            return
        }
        visibleTabs.firstOrNull { it.id == selectedType }?.let { tab ->
            TACZAsciiFontHelper.drawString(fontRenderer, tab.displayName, 150, 32, TITLE_COLOR)
        }
        TACZAsciiFontHelper.drawString(fontRenderer, I18n.format("gui.tacz.gun_smith_table.ingredient"), 254, 50, TITLE_COLOR)
        val recipe = selectedRecipe
        drawCenteredText(I18n.format("gui.tacz.gun_smith_table.craft"), 312, 167, if (recipe != null) 0xFFFFFF else 0x888888)
        if (recipe != null && !filterPanelVisible) {
            val count = I18n.format("gui.tacz.gun_smith_table.count", recipe.result.count)
            TACZAsciiFontHelper.drawString(fontRenderer, count, 254, 140, TITLE_COLOR)
        }
    }

    private fun drawCenteredText(text: String, centerX: Int, y: Int, color: Int) {
        TACZAsciiFontHelper.drawString(fontRenderer, text, centerX - TACZAsciiFontHelper.getStringWidth(fontRenderer, text) / 2, y, color)
    }

    /** 按当前筛选条件重新归类配方，尽量保留已选的分类和配方（上游 classifyRecipes + updateSelectedRecipeAfterFiltering） */
    private fun refreshRecipeState() {
        val namespaces = filterList.selectedNamespaces
        val recipes = if (namespaces != null && namespaces.isEmpty()) {
            emptyList()
        } else {
            LegacyGunSmithingRuntime.visibleRecipes(
                blockId = blockId,
                selectedTab = null,
                selectedNamespaces = namespaces.orEmpty(),
                searchText = filterList.searchText,
                heldStack = heldStack(),
                byHandOnly = filterList.byHand,
            )
        }
        val recipeGroups = recipes.groupBy(LegacyGunSmithRecipe::group)
        visibleTabs = LegacyGunSmithingRuntime.tabsForBlock(blockId).filter { tab -> !recipeGroups[tab.id].isNullOrEmpty() }
        if (visibleTabs.none { it.id == selectedType }) {
            selectedType = visibleTabs.firstOrNull()?.id
            indexPage = 0
        }
        selectedRecipeList = recipeGroups[selectedType].orEmpty()
        val selectedId = selectedRecipe?.id
        selectedRecipe = selectedRecipeList.firstOrNull { it.id == selectedId } ?: selectedRecipeList.firstOrNull()
        typePage = typePage.coerceIn(0, lastPage(visibleTabs.size, TABS_PER_PAGE))
        indexPage = indexPage.coerceIn(0, lastPage(selectedRecipeList.size, RESULTS_PER_PAGE))
        updateIngredientCounts()
        updateEmptyByHandHint()
    }

    private fun lastPage(size: Int, perPage: Int): Int = (size - 1).coerceAtLeast(0) / perPage

    /** 上游 addEmptyByHandFilterHint：手持物品筛选没有任何结果时，右侧只显示提示和清除按钮 */
    private fun updateEmptyByHandHint() {
        emptyByHandHint = emptyList()
        if (visibleTabs.isNotEmpty() || !filterList.byHand || !LegacyGunSmithingRuntime.canFilterByHeldItem(heldStack())) {
            return
        }
        // .lang 文件里不能直接换行，写成字面的 \\n
        emptyByHandHint = I18n.format("gui.tacz.gun_smith_table.filter.hand.empty").replace("\\n", "\n").split('\n')
            .flatMap { TACZAsciiFontHelper.listFormattedStringToWidth(fontRenderer, it, 184) }
        emptyByHandHintY = (187 - emptyByHandHint.size * HINT_LINE_HEIGHT - 10 - 18) / 2
    }

    private fun rebuildWidgets() {
        if (handlingClick) {
            pendingRebuild = true
            return
        }
        buttonList.clear()
        labelList.clear()
        tabButtons.clear()
        resultButtons.clear()

        addButton(FlatButton(BUTTON_FILTER, guiLeft - 10, guiTop, 9, 9, "F", tooltipLines = listOf(I18n.format("gui.tacz.gun_smith_table.filter"))))
        if (visibleTabs.isNotEmpty()) {
            addButton(TexturedButton(BUTTON_TYPE_PREV, guiLeft + 136, guiTop + 4, 18, 20, 0, 162, tooltipLines = listOf(I18n.format("tooltip.tacz.page.previous"))))
            addButton(TexturedButton(BUTTON_TYPE_NEXT, guiLeft + 327, guiTop + 4, 18, 20, 20, 162, tooltipLines = listOf(I18n.format("tooltip.tacz.page.next"))))
        }
        if (selectedRecipeList.isNotEmpty()) {
            addButton(TexturedButton(BUTTON_RESULT_PREV, guiLeft + 143, guiTop + 56, 96, 6, 40, 166, tooltipLines = listOf(I18n.format("tooltip.tacz.page.previous"))))
            addButton(TexturedButton(BUTTON_RESULT_NEXT, guiLeft + 143, guiTop + 171, 96, 6, 40, 186, tooltipLines = listOf(I18n.format("tooltip.tacz.page.next"))))
        }
        if (emptyByHandHint.isEmpty()) {
            addButton(TexturedButton(BUTTON_CRAFT, guiLeft + 289, guiTop + 162, 48, 18, 138, 164).apply { enabled = selectedRecipe != null })
        } else {
            val y = guiTop + emptyByHandHintY + emptyByHandHint.size * HINT_LINE_HEIGHT + 10
            addButton(FlatButton(BUTTON_CLEAR_HAND_FILTER, guiLeft + 190, y, 100, 18, I18n.format("gui.tacz.gun_smith_table.filter.hand.clear")))
        }

        if (!filterPanelVisible) {
            addButton(TexturedButton(BUTTON_SCALE_UP, guiLeft + 5, guiTop + 5, 10, 10, 188, 173, tooltipLines = listOf(I18n.format("gui.tacz.gun_smith_table.scale.increase"))))
            addButton(TexturedButton(BUTTON_SCALE_DOWN, guiLeft + 17, guiTop + 5, 10, 10, 200, 173, tooltipLines = listOf(I18n.format("gui.tacz.gun_smith_table.scale.decrease"))))
            addButton(TexturedButton(BUTTON_SCALE_RESET, guiLeft + 29, guiTop + 5, 10, 10, 212, 173, tooltipLines = listOf(I18n.format("gui.tacz.gun_smith_table.scale.reset"))))
            val refitButton = FlatButton(
                BUTTON_REFIT,
                guiLeft + 6,
                guiTop + 162,
                102,
                18,
                I18n.format("gui.tacz.gun_smith_table.refit"),
                tooltipLines = refitTooltipLines(),
            )
            refitButton.enabled = canOpenHeldGunRefit()
            addButton(refitButton)
            addButton(TexturedButton(BUTTON_URL, guiLeft + 112, guiTop + 164, 18, 18, 149, 211, tooltipLines = listOf(I18n.format("gui.tacz.gun_smith_table.pack_url"))))
        }

        val visibleTabSlice = visibleTabs.drop(typePage * TABS_PER_PAGE).take(TABS_PER_PAGE)
        visibleTabSlice.forEachIndexed { index, tab ->
            val button = TabButton(
                id = BUTTON_TAB_BASE + index,
                x = guiLeft + 157 + 24 * index,
                y = guiTop + 2,
                tab = tab,
                selected = selectedType == tab.id,
            )
            tabButtons += button
            addButton(button)
        }

        val visibleResultSlice = selectedRecipeList.drop(indexPage * RESULTS_PER_PAGE).take(RESULTS_PER_PAGE)
        visibleResultSlice.forEachIndexed { index, recipe ->
            val button = ResultButton(
                id = BUTTON_RESULT_BASE + index,
                x = guiLeft + 144,
                y = guiTop + 66 + 17 * index,
                recipe = recipe,
                selected = selectedRecipe?.id == recipe.id,
            )
            resultButtons += button
            addButton(button)
        }
    }

    private fun updateIngredientCounts() {
        val recipe = selectedRecipe ?: run {
            ingredientCounts.clear()
            return
        }
        ingredientCounts.clear()
        recipe.materials.forEachIndexed { index, ingredient ->
            ingredientCounts[index] = LegacyGunSmithingRuntime.ingredientCount(mc.player ?: return@forEachIndexed, ingredient)
        }
    }

    private fun tryCraft() {
        val recipe = selectedRecipe ?: return
        val player = mc.player ?: return
        if (!LegacyGunSmithingRuntime.canCraft(player, recipe)) {
            return
        }
        TACZNetworkHandler.sendToServer(ClientMessageGunSmithCraft(menu.windowId, recipe.id))
    }

    private fun openSelectedPackUrl() {
        val url = selectedPackInfo()?.url?.takeIf(String::isNotBlank) ?: return
        pendingUrl = url
        mc.displayGuiScreen(GuiConfirmOpenLink(this, url, URL_CONFIRM_ID, false))
    }

    /** 产物所属枪包的信息 */
    private fun selectedPackInfo(): TACZPackInfo? {
        val id = selectedRecipe?.result?.let(LegacyGunSmithingRuntime::resultContentId) ?: return null
        return TACZGunPackRuntimeRegistry.getSnapshot().packInfos[id.namespace]
    }

    /** 上游 renderLeftModel：按 FIXED 视角渲染产物，俯角 15°，每 8 秒转一圈，超出预览框的部分裁掉 */
    private fun renderPreviewItem() {
        val recipe = selectedRecipe ?: return
        GuiDrawing.scissor(guiLeft + 3, guiTop + 16, 128, 99) {
            GlStateManager.pushMatrix()
            GlStateManager.translate(guiLeft + 68f, guiTop + 58f, 200f)
            GlStateManager.scale(previewScale.toFloat(), -previewScale.toFloat(), previewScale.toFloat())
            GlStateManager.rotate(15f, 1f, 0f, 0f)
            GlStateManager.rotate((GunTime.nowMillis() % PREVIEW_ROTATION_PERIOD_MS) * 360f / PREVIEW_ROTATION_PERIOD_MS, 0f, 1f, 0f)
            // 上游的法线不包含预览的旋转，所以光源跟着模型一起转；方向与 1.20 的 Lighting.setupForFlatItems 相同
            GlStateManager.pushMatrix()
            GlStateManager.scale(1f, -1f, 1f)
            GlStateManager.rotate(-22.5f, 0f, 1f, 0f)
            GlStateManager.rotate(135f, 1f, 0f, 0f)
            RenderHelper.enableStandardItemLighting()
            GlStateManager.popMatrix()
            mc.textureManager.bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE)
            GlStateManager.enableRescaleNormal()
            GlStateManager.enableDepth()
            GlStateManager.enableAlpha()
            GlStateManager.enableBlend()
            GlStateManager.tryBlendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO,
            )
            GlStateManager.color(1f, 1f, 1f, 1f)
            itemRender.renderItem(recipe.result, ItemCameraTransforms.TransformType.FIXED)
            GlStateManager.disableRescaleNormal()
            RenderHelper.disableStandardItemLighting()
            GlStateManager.popMatrix()
        }
        GlStateManager.color(1f, 1f, 1f, 1f)
    }

    /** 选中某个配方，并翻到它所在的分类和页（上游 applyRequestedRecipeSelection） */
    internal fun selectRecipe(recipeId: ResourceLocation): Boolean {
        val recipe = LegacyGunSmithingRuntime.recipes()[recipeId]
            ?.takeIf { LegacyGunSmithingRuntime.isVisibleForWorkbench(it, blockId) } ?: return false
        selectedType = recipe.group
        selectedRecipe = recipe
        refreshRecipeState()
        if (selectedRecipe?.id != recipeId) {
            // 被玩家自己的筛选条件藏起来了
            filterList.clearFilters()
            selectedType = recipe.group
            selectedRecipe = recipe
            refreshRecipeState()
        }
        filterPanelVisible = false
        typePage = visibleTabs.indexOfFirst { it.id == selectedType }.coerceAtLeast(0) / TABS_PER_PAGE
        indexPage = selectedRecipeList.indexOfFirst { it.id == recipeId }.coerceAtLeast(0) / RESULTS_PER_PAGE
        rebuildWidgets()
        return selectedRecipe?.id == recipeId
    }

    /** 测试用：展开左侧筛选列表 */
    internal fun openFilterPanelForTest() {
        filterPanelVisible = true
        rebuildWidgets()
    }

    private fun canOpenHeldGunRefit(): Boolean {
        val player = mc.player ?: return false
        return LegacyGunRefitRuntime.canOpenRefit(player.heldItemMainhand)
    }

    private fun openRefitScreenFromWorkbench() {
        if (!canOpenHeldGunRefit()) {
            return
        }
        mc.player?.closeScreen()
        mc.addScheduledTask {
            mc.displayGuiScreen(GunRefitScreen())
        }
    }

    private fun refitTooltipLines(): List<String> {
        return if (canOpenHeldGunRefit()) {
            listOf(I18n.format("gui.tacz.gun_smith_table.refit"))
        } else {
            listOf(I18n.format("gui.tacz.gun_smith_table.refit.unavailable"))
        }
    }

    /** 上游 renderPackInfo：名称 0.75 倍、其余半字号。下方有“打开改装”按钮，超出可用高度的行不画 */
    private fun renderPackInfo() {
        val recipe = selectedRecipe ?: return
        if (LegacyGunSmithingRuntime.resultContentId(recipe.result) == null) {
            return
        }
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val packInfo = selectedPackInfo()
        val left = guiLeft + 6
        if (packInfo == null) {
            TACZAsciiFontHelper.drawString(fontRenderer, I18n.format("gui.tacz.gun_smith_table.error"), left, guiTop + 122, 0xAF0000)
            TACZAsciiFontHelper.drawString(fontRenderer, I18n.format("gui.tacz.gun_smith_table.error.id", recipe.id), left, guiTop + 134, 0xAF0000)
            return
        }
        val name = TACZGunPackPresentation.localizedText(snapshot, packInfo.name) ?: recipe.sourceNamespace
        GlStateManager.pushMatrix()
        GlStateManager.scale(0.75f, 0.75f, 1f)
        TACZAsciiFontHelper.drawString(fontRenderer, name, (left / 0.75f).toInt(), ((guiTop + 122) / 0.75f).toInt(), PACK_INFO_COLOR)
        GlStateManager.popMatrix()

        GlStateManager.pushMatrix()
        GlStateManager.scale(0.5f, 0.5f, 1f)
        val x = left * 2
        var y = (guiTop + 123) * 2
        val bottom = (guiTop + 161) * 2
        fun line(text: String, height: Int) {
            if (y + 8 <= bottom) {
                TACZAsciiFontHelper.drawString(fontRenderer, text, x, y, PACK_INFO_COLOR)
            }
            y += height
        }
        val versionX = x + (TACZAsciiFontHelper.getStringWidth(fontRenderer, name) * 1.5f).toInt() + 5
        TACZAsciiFontHelper.drawString(fontRenderer, "§nv${packInfo.version}", versionX, y, PACK_INFO_COLOR)
        y += 14
        val description = TACZGunPackPresentation.localizedText(snapshot, packInfo.description) ?: packInfo.description
        if (description.isNotBlank()) {
            TACZAsciiFontHelper.listFormattedStringToWidth(fontRenderer, description, PACK_INFO_WRAP_WIDTH).forEach { line(it, 9) }
            y += 3
        }
        line(I18n.format("gui.tacz.gun_smith_table.license") + packInfo.license, 12)
        if (packInfo.authors.isNotEmpty()) {
            line(I18n.format("gui.tacz.gun_smith_table.authors") + packInfo.authors.joinToString(", "), 12)
        }
        line(I18n.format("gui.tacz.gun_smith_table.date") + packInfo.date, 12)
        GlStateManager.popMatrix()
    }

    private fun renderIngredients() {
        val recipe = selectedRecipe ?: return
        recipe.materials.take(MAX_INGREDIENTS).forEachIndexed { index, ingredient ->
            val column = index % 2
            val row = index / 2
            val x = guiLeft + 254 + 45 * column
            val y = guiTop + 62 + 17 * row
            val stack = displayedIngredientStack(ingredient)
            if (stack != null) {
                // 背景层绘制时 GUI 物品光照处于关闭状态，不开启会导致 3D/自定义渲染物品发暗
                RenderHelper.enableGUIStandardItemLighting()
                itemRender.renderItemAndEffectIntoGUI(stack, x, y)
                RenderHelper.disableStandardItemLighting()
            }
            val need = ingredient.count
            val has = ingredientCounts[index] ?: 0
            val color = if (mc.player?.capabilities?.isCreativeMode == true || has >= need) 0xFFFFFF else 0xFF0000
            GlStateManager.pushMatrix()
            GlStateManager.translate(0f, 0f, 200f)
            GlStateManager.scale(0.5f, 0.5f, 1f)
            val label = if (mc.player?.capabilities?.isCreativeMode == true) "$need/∞" else "$need/$has"
            TACZAsciiFontHelper.drawString(fontRenderer, label, (x + 17) * 2, (y + 10) * 2, color)
            GlStateManager.popMatrix()
        }
    }

    private fun renderHoveredTooltips(mouseX: Int, mouseY: Int) {
        tabButtons.firstOrNull { it.isMouseOver(mouseX, mouseY) }?.let { button ->
            TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, listOf(button.tab.displayName), Runnable { drawHoveringText(listOf(button.tab.displayName), mouseX, mouseY) })
            return
        }
        buttonList.asSequence()
            .filterIsInstance<HoverTooltipButton>()
            .firstOrNull { it.isMouseOver(mouseX, mouseY) && it.tooltipLines.isNotEmpty() }
            ?.let { button ->
                TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, button.tooltipLines, Runnable { drawHoveringText(button.tooltipLines, mouseX, mouseY) })
                return
            }
        resultButtons.firstOrNull { it.isMouseOver(mouseX, mouseY) }?.let { button ->
            val tooltipFlag = if (mc.gameSettings.advancedItemTooltips) ITooltipFlag.TooltipFlags.ADVANCED else ITooltipFlag.TooltipFlags.NORMAL
            val tooltipLines = button.recipe.result.getTooltip(mc.player, tooltipFlag)
            TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, tooltipLines, Runnable { renderToolTip(button.recipe.result, mouseX, mouseY) })
            return
        }
        selectedRecipe?.materials?.take(MAX_INGREDIENTS)?.forEachIndexed { index, ingredient ->
            val column = index % 2
            val row = index / 2
            val x = guiLeft + 254 + 45 * column
            val y = guiTop + 62 + 17 * row
            if (mouseX in x until (x + 16) && mouseY in y until (y + 16)) {
                val stack = displayedIngredientStack(ingredient)
                if (stack != null) {
                    val lines = ingredientTooltip(stack)
                    GuiUtils.preItemToolTip(stack)
                    TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, lines, Runnable { drawHoveringText(lines, mouseX, mouseY) })
                    GuiUtils.postItemToolTip()
                } else {
                    val lines = listOf(I18n.format("gui.tacz.gun_smith_table.missing_ingredient"))
                    TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, lines, Runnable { drawHoveringText(lines, mouseX, mouseY) })
                }
                return
            }
        }
    }

    /** 有多种可用材料时每秒轮换显示一种；提示文字必须与当前显示的一致 */
    private fun displayedIngredientStack(ingredient: LegacyGunSmithIngredient): ItemStack? {
        val stacks = displayStacks(ingredient)
        return if (stacks.isEmpty()) null else stacks[(GunTime.nowMillis() / 1_000L % stacks.size).toInt()]
    }

    /** 上游 getIngredientTooltip：名称下面加一行所属创造模式标签页 */
    private fun ingredientTooltip(stack: ItemStack): List<String> {
        val tooltipFlag = if (mc.gameSettings.advancedItemTooltips) ITooltipFlag.TooltipFlags.ADVANCED else ITooltipFlag.TooltipFlags.NORMAL
        val lines = stack.getTooltip(mc.player, tooltipFlag).toMutableList()
        LegacyCreativeTabs.tabOf(stack)?.let { tab -> lines.add(minOf(1, lines.size), "§9" + I18n.format(tab.translationKey)) }
        return lines
    }

    /**
     * 用于显示的材料物品。矿物词典材料常带通配元数据（32767），直接渲染会显示为紫黑色的缺失材质，
     * 这里与 JEI 一样换成元数据 0 再显示。
     */
    private fun displayStacks(ingredient: LegacyGunSmithIngredient): List<ItemStack> =
        ingredient.ingredient.getMatchingStacks().map { stack ->
            stack.copy().also { copy ->
                if (copy.metadata == OreDictionary.WILDCARD_VALUE) {
                    copy.itemDamage = 0
                }
            }
        }

    private fun scrollResults(wheel: Int) {
        indexPage = (indexPage - Integer.signum(wheel)).coerceIn(0, lastPage(selectedRecipeList.size, RESULTS_PER_PAGE))
        rebuildWidgets()
    }

    private fun isInsideResultArea(mouseX: Int, mouseY: Int): Boolean =
        mouseX in (guiLeft + 143)..(guiLeft + 237) && mouseY in (guiTop + 66)..(guiTop + 151)

    private fun namespaceDisplayName(namespace: String): String {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val key = snapshot.packInfos[namespace]?.name
        return com.tacz.legacy.common.resource.TACZGunPackPresentation.localizedText(snapshot, key)
            ?: namespace
    }

    private interface HoverTooltipButton {
        val tooltipLines: List<String>
        fun isMouseOver(mouseX: Int, mouseY: Int): Boolean
    }

    private inner class FlatButton(
        id: Int,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        displayString: String,
        override val tooltipLines: List<String> = emptyList(),
    ) : GuiButton(id, x, y, width, height, displayString), HoverTooltipButton {
        override fun drawButton(mc: net.minecraft.client.Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
            if (!visible) {
                return
            }
            hovered = isMouseOver(mouseX, mouseY)
            drawRect(x, y, x + width, y + height, 0xAF222222.toInt())
            if (hovered) {
                val border = 0xFFF3EFE0.toInt()
                drawHorizontalLine(x, x + width - 1, y, border)
                drawHorizontalLine(x, x + width - 1, y + height - 1, border)
                drawVerticalLine(x, y, y + height - 1, border)
                drawVerticalLine(x + width - 1, y, y + height - 1, border)
            }
            val textColor = if (enabled) 0xF3EFE0 else 0x777777
            TACZAsciiFontHelper.drawCenteredStringWithShadow(fontRenderer, displayString, x + width / 2, y + (height - 8) / 2, textColor)
        }

        override fun isMouseOver(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
    }

    private inner class TexturedButton(
        id: Int,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        private val u: Int,
        private val v: Int,
        override val tooltipLines: List<String> = emptyList(),
    ) : GuiButton(id, x, y, width, height, ""), HoverTooltipButton {
        override fun drawButton(mc: net.minecraft.client.Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
            if (!visible) {
                return
            }
            hovered = enabled && isMouseOver(mouseX, mouseY)
            mc.textureManager.bindTexture(TEXTURE)
            GlStateManager.color(1f, 1f, 1f, 1f)
            // 悬停状态的贴图紧接在普通状态下方
            drawTexturedModalRect(x, y, u, if (hovered) v + height else v, width, height)
        }

        override fun isMouseOver(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
    }

    private inner class TabButton(
        id: Int,
        x: Int,
        y: Int,
        val tab: LegacyGunSmithTab,
        private val selected: Boolean,
    ) : GuiButton(id, x, y, 24, 25, "") {
        override fun drawButton(mc: net.minecraft.client.Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
            if (!visible) {
                return
            }
            hovered = isMouseOver(mouseX, mouseY)
            mc.textureManager.bindTexture(TEXTURE)
            val vOffset = if (hovered) 204 + height else 204
            val uOffset = if (selected) 0 else 26
            GlStateManager.enableBlend()
            GlStateManager.tryBlendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ZERO,
            )
            drawTexturedModalRect(x, y, uOffset, vOffset, width, height)
            GlStateManager.disableBlend()
            RenderHelper.enableGUIStandardItemLighting()
            itemRender.renderItemAndEffectIntoGUI(tab.icon, x + 4, y + 5)
            RenderHelper.disableStandardItemLighting()
        }

        fun isMouseOver(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
    }

    private inner class ResultButton(
        id: Int,
        x: Int,
        y: Int,
        val recipe: LegacyGunSmithRecipe,
        private val selected: Boolean,
    ) : GuiButton(id, x, y, 94, 16, "") {
        override fun drawButton(mc: net.minecraft.client.Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
            if (!visible) {
                return
            }
            hovered = isMouseOver(mouseX, mouseY)
            mc.textureManager.bindTexture(TEXTURE)
            when {
                selected && hovered -> drawTexturedModalRect(x - 1, y - 1, 52, 229, width + 2, height + 2)
                selected -> drawTexturedModalRect(x, y, 53, 230, width, height)
                hovered -> drawTexturedModalRect(x - 1, y - 1, 52, 211, width + 2, height + 2)
                else -> drawTexturedModalRect(x, y, 53, 212, width, height)
            }
            RenderHelper.enableGUIStandardItemLighting()
            itemRender.renderItemAndEffectIntoGUI(recipe.result, x + 1, y)
            RenderHelper.disableStandardItemLighting()
            GuiDrawing.drawScrollingString(fontRenderer, recipe.result.displayName, x + 20, y + 4, x + 92, y + 13, 0xFFFFFF)
        }

        fun isMouseOver(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
    }

    private companion object {
        const val PREVIEW_ROTATION_PERIOD_MS: Long = 8000L
        val TEXTURE: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "textures/gui/gun_smith_table.png")
        val SIDE_TEXTURE: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "textures/gui/gun_smith_table_side.png")

        const val TITLE_COLOR: Int = 0x555555
        const val BUTTON_FILTER: Int = 1
        const val BUTTON_CRAFT: Int = 2
        const val BUTTON_TYPE_PREV: Int = 3
        const val BUTTON_TYPE_NEXT: Int = 4
        const val BUTTON_RESULT_PREV: Int = 5
        const val BUTTON_RESULT_NEXT: Int = 6
        const val BUTTON_SCALE_UP: Int = 7
        const val BUTTON_SCALE_DOWN: Int = 8
        const val BUTTON_SCALE_RESET: Int = 9
        const val BUTTON_CLEAR_HAND_FILTER: Int = 10
        const val BUTTON_URL: Int = 12
        const val BUTTON_REFIT: Int = 15

        /** 半字号绘制时的换行宽度 */
        const val PACK_INFO_WRAP_WIDTH: Int = 245
        const val PACK_INFO_COLOR: Int = 0x555555
        const val HINT_LINE_HEIGHT: Int = 11
        const val BUTTON_TAB_BASE: Int = 1000
        const val BUTTON_RESULT_BASE: Int = 2000
        const val URL_CONFIRM_ID: Int = 77
        const val TABS_PER_PAGE: Int = 7
        const val RESULTS_PER_PAGE: Int = 6
        const val MAX_INGREDIENTS: Int = 12
    }
}
