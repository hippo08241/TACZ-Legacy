package com.tacz.legacy.client.gui

import com.tacz.legacy.sound.SoundManager
import com.tacz.legacy.client.sound.TACZClientGunSoundCoordinator
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.client.foundation.TACZAsciiFontHelper
import com.tacz.legacy.client.animation.screen.RefitTransform
import com.tacz.legacy.client.input.LegacyKeyBindings
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.application.refit.LegacyRefitInventorySlot
import com.tacz.legacy.common.item.AttachmentVariants
import com.tacz.legacy.common.item.SlotAdapters
import com.tacz.legacy.common.item.VirtualOemAttachment
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessageInstallVirtualAttachment
import com.tacz.legacy.common.network.message.client.ClientMessageLaserColor
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerFireSelect
import com.tacz.legacy.common.network.message.client.ClientMessageRefitGun
import com.tacz.legacy.common.network.message.client.ClientMessageSetAttachmentVariant
import com.tacz.legacy.common.network.message.client.ClientMessageSetSlotAdapter
import com.tacz.legacy.common.network.message.client.ClientMessageUnloadAttachment
import com.tacz.legacy.common.resource.TACZAttachmentLaserConfigDefinition
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.client.gui.Gui
import net.minecraft.client.gui.GuiButton
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.client.renderer.Tessellator
import net.minecraft.client.renderer.vertex.DefaultVertexFormats
import net.minecraft.client.resources.I18n
import net.minecraft.client.settings.KeyBinding
import net.minecraft.client.util.ITooltipFlag
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.TextComponentTranslation
import net.minecraftforge.fml.client.config.GuiUtils
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.lwjgl.input.Keyboard
import org.lwjgl.input.Mouse
import org.lwjgl.opengl.GL11
import java.awt.Color
import java.util.Locale

@SideOnly(Side.CLIENT)
internal class GunRefitScreen : GuiScreen() {
	private var currentPage: Int = 0
	private var selectedType: AttachmentType = AttachmentType.NONE
	private var gunOverviewSelected: Boolean = true

	private val slotButtons: MutableList<AttachmentSlotButton> = mutableListOf()
	private val inventoryButtons: MutableList<InventoryAttachmentButton> = mutableListOf()
	private val optionButtons: MutableMap<Int, () -> Unit> = mutableMapOf()
	private var unloadButton: UnloadButton? = null
	private var pageUpButton: TurnPageButton? = null
	private var pageDownButton: TurnPageButton? = null
	private var hueSlider: ColorSliderButton? = null
	private var saturationSlider: ColorSliderButton? = null
	private var lockedYaw: Float? = null
	private var lockedPitch: Float? = null
	private var originalThirdPersonView: Int? = null

	init {
		RefitTransform.init()
	}

	override fun initGui() {
		if (handlingClick) {
			// 点击处理期间推迟重建，见 mouseClicked
			pendingInit = true
			return
		}
		super.initGui()
		buttonList.clear()
		slotButtons.clear()
		inventoryButtons.clear()
		optionButtons.clear()
		unloadButton = null
		pageUpButton = null
		pageDownButton = null
		hueSlider = null
		saturationSlider = null

		if (!canStayOpen()) {
			restoreViewFocusLock()
			mc.displayGuiScreen(null)
			return
		}

		captureAndApplyViewFocusLock()
		syncSelectionFromTransform()
		normalizeSelection()
		addTopButtons()
		addSlotButtons()
		addInventoryButtons()
		addOptionButtons()
		addLaserControls()
	}

	override fun doesGuiPauseGame(): Boolean = false

	private var handlingClick: Boolean = false
	private var pendingInit: Boolean = false

	override fun mouseClicked(mouseX: Int, mouseY: Int, mouseButton: Int) {
		// 原版 GuiScreen.mouseClicked 在 actionPerformed 后不会 break。若在遍历按钮时调用 initGui 重建按钮，
		// 新生成在同一位置的“下一页”按钮会被同一次点击连续触发，导致直接跳到最后一页。
		handlingClick = true
		try {
			super.mouseClicked(mouseX, mouseY, mouseButton)
		} finally {
			handlingClick = false
		}
		if (pendingInit) {
			pendingInit = false
			if (mc.currentScreen === this) {
				initGui()
			}
		}
	}

	override fun updateScreen() {
		super.updateScreen()
		if (!canStayOpen()) {
			restoreViewFocusLock()
			mc.displayGuiScreen(null)
			return
		}
		enforceViewAndInputFocusLock()
	}

	override fun handleMouseInput() {
		super.handleMouseInput()
		val wheel = Mouse.getEventDWheel()
		if (wheel == 0) {
			return
		}

		val mouseX = Mouse.getEventX() * width / mc.displayWidth
		val mouseY = height - Mouse.getEventY() * height / mc.displayHeight - 1
		val delta = if (wheel > 0) -1 else 1
		if (isMouseInAttachmentPanel(mouseX, mouseY)) {
			currentPage = (currentPage + delta).coerceIn(0, inventoryMaxPage())
			initGui()
			return
		}
		if (isMouseInSlotBar(mouseX, mouseY)) {
			cycleSlot(delta)
		}
	}

	override fun keyTyped(typedChar: Char, keyCode: Int) {
		when (keyCode) {
			Keyboard.KEY_ESCAPE, LegacyKeyBindings.REFIT.keyCode -> {
				mc.displayGuiScreen(null)
				return
			}

			Keyboard.KEY_TAB -> {
				HIDE_GUN_PROPERTY_PANEL = !HIDE_GUN_PROPERTY_PANEL
				initGui()
				return
			}
		}
		super.keyTyped(typedChar, keyCode)
	}

	override fun onGuiClosed() {
		val player = currentPlayer()
		val gunStack = currentGunStack()
		if (player != null && !gunStack.isEmpty && gunStack.item is IGun) {
			TACZNetworkHandler.sendToServer(ClientMessageLaserColor(gunStack, player.inventory.currentItem))
		}
		restoreViewFocusLock()
		super.onGuiClosed()
	}

	override fun actionPerformed(button: GuiButton) {
		when (button.id) {
			BUTTON_TOGGLE_PROPERTIES -> {
				HIDE_GUN_PROPERTY_PANEL = !HIDE_GUN_PROPERTY_PANEL
				initGui()
			}

			BUTTON_FIRE_SELECT -> {
				val player = currentPlayer() ?: return
				val gunStack = currentGunStack()
				val iGun = gunStack.item as? IGun ?: return
				val before = iGun.getFireMode(gunStack)
				IGunOperator.fromLivingEntity(player).fireSelect()
				if (before != iGun.getFireMode(gunStack)) {
					TACZNetworkHandler.sendToServer(ClientMessagePlayerFireSelect())
				}
				initGui()
			}
			BUTTON_PAGE_UP -> {
				currentPage = (currentPage - 1).coerceAtLeast(0)
				initGui()
			}

			BUTTON_PAGE_DOWN -> {
				currentPage = (currentPage + 1).coerceAtMost(inventoryMaxPage())
				initGui()
			}

			BUTTON_UNLOAD -> tryUnloadSelectedAttachment()
			else -> {
				slotButtons.firstOrNull { it.id == button.id }?.let { slotButton ->
					if (!slotButton.isAllowed()) {
						changeSelectedType(AttachmentType.NONE)
					} else if (selectedType == slotButton.type) {
						changeSelectedType(AttachmentType.NONE)
					} else {
						changeSelectedType(slotButton.type)
					}
					return
				}
				optionButtons[button.id]?.let { action ->
					action()
					return
				}
				inventoryButtons.firstOrNull { it.id == button.id }?.let { inventoryButton ->
					val player = currentPlayer() ?: return
					sendInstallCandidate(player, inventoryButton.candidate)
				}
			}
		}
	}

	override fun drawScreen(mouseX: Int, mouseY: Int, partialTicks: Float) {
		val gunStack = currentGunStack()

		if (gunStack.isEmpty) {
			TACZAsciiFontHelper.drawCenteredStringWithShadow(fontRenderer, I18n.format("gui.tacz.gun_smith_table.refit.unavailable"), width / 2, 60, 0xFF6666)
			super.drawScreen(mouseX, mouseY, partialTicks)
			return
		}

		if (!HIDE_GUN_PROPERTY_PANEL) {
			drawPropertyDiagrams()
		}

		super.drawScreen(mouseX, mouseY, partialTicks)
		renderHoveredTooltips(mouseX, mouseY)
	}

	fun refreshFromServer() {
		syncSelectionFromTransform()
		initGui()
	}

	fun triggerFocusedSmokeSelectType(): AttachmentType? {
		val player = currentPlayer() ?: return null
		val allowed = allowedAttachmentTypes()
		if (allowed.isEmpty()) {
			return null
		}
		val gunStack = currentGunStack()
		val preferred = focusedSmokePreferredAttachmentType()?.takeIf { type ->
			type != AttachmentType.NONE && allowed.contains(type) && (
				!LegacyGunRefitRuntime.displayedAttachment(gunStack, type).isEmpty || compatibleCandidates(player, type).isNotEmpty()
			)
		}
		val currentValid = selectedType.takeIf { type ->
			type != AttachmentType.NONE && (
				!LegacyGunRefitRuntime.displayedAttachment(gunStack, type).isEmpty || compatibleCandidates(player, type).isNotEmpty()
				)
		}
		val chosen = preferred
			?: currentValid
			?: allowed.firstOrNull { type ->
				!LegacyGunRefitRuntime.displayedAttachment(gunStack, type).isEmpty || compatibleCandidates(player, type).isNotEmpty()
			}
			?: allowed.firstOrNull()
			?: return null
		if (!changeSelectedType(chosen)) {
			return null
		}
		return chosen
	}

	fun triggerFocusedSmokeToggleProperties(): Boolean {
		val toggleButton = buttonList.firstOrNull { it.id == BUTTON_TOGGLE_PROPERTIES } ?: return HIDE_GUN_PROPERTY_PANEL
		actionPerformed(toggleButton)
		return HIDE_GUN_PROPERTY_PANEL
	}

	fun triggerFocusedSmokeInstallFirstCandidate(): ResourceLocation? {
		val preferredAttachmentId = focusedSmokePreferredAttachmentId()
		val player = currentPlayer()
		val preferredCandidate = if (player == null || preferredAttachmentId == null) {
			null
		} else {
			compatibleCandidates(player, selectedType).firstOrNull { candidate ->
				val attachment = candidate.stack.item as? IAttachment ?: return@firstOrNull false
				attachment.getAttachmentId(candidate.stack) == preferredAttachmentId
			}
		}
		if (player != null && preferredCandidate != null) {
			return installFocusedSmokeCandidate(player, preferredCandidate)
		}
		val button = when (selectedType) {
			AttachmentType.LASER -> inventoryButtons
				.asSequence()
				.mapNotNull { inventoryButton ->
					val attachment = inventoryButton.candidate.stack.item as? IAttachment ?: return@mapNotNull null
					val attachmentId = attachment.getAttachmentId(inventoryButton.candidate.stack)
					val laserConfig = TACZGunPackPresentation.resolveAttachmentLaserConfig(
						TACZGunPackRuntimeRegistry.getSnapshot(),
						attachmentId,
					) ?: return@mapNotNull null
					if (!laserConfig.canEdit) {
						return@mapNotNull null
					}
					Triple(inventoryButton, laserConfig.length, attachmentId.namespace.equals("tacz", ignoreCase = true))
				}
				.sortedWith(
					compareByDescending<Triple<InventoryAttachmentButton, Int, Boolean>> { it.third }
						.thenByDescending { it.second }
				)
				.map { it.first }
				.firstOrNull()
				?: inventoryButtons.firstOrNull()
			else -> inventoryButtons.firstOrNull()
		} ?: return null
		val attachmentId = (button.candidate.stack.item as? IAttachment)?.getAttachmentId(button.candidate.stack) ?: return null
		actionPerformed(button)
		return attachmentId
	}

	private fun installFocusedSmokeCandidate(player: EntityPlayerSP, candidate: RefitCandidate): ResourceLocation? =
		sendInstallCandidate(player, candidate)

	fun focusedSmokeSelectedType(): AttachmentType = selectedType

	fun focusedSmokeSelectedAttachmentId(): ResourceLocation? {
		if (selectedType == AttachmentType.NONE) {
			return null
		}
		return currentIGun()?.getAttachmentId(currentGunStack(), selectedType)
	}

	fun triggerFocusedSmokeAdjustLaserPreview(): Int? {
		val currentColor = currentEditableLaserColor() ?: return null
		val hue = hueSlider ?: return null
		val saturation = saturationSlider ?: return null
		val targetColor = focusedSmokeTargetLaserColor(currentColor)
		val targetHsb = Color.RGBtoHSB(
			(targetColor shr 16) and 0xFF,
			(targetColor shr 8) and 0xFF,
			targetColor and 0xFF,
			null,
		)
		hue.setSliderValue(targetHsb[0].toDouble(), notify = false)
		saturation.setSliderValue(targetHsb[1].toDouble(), notify = false)
		applyLaserPreview()
		return currentEditableLaserColor()
	}

	private fun canStayOpen(): Boolean {
		val player = currentPlayer() ?: return false
		return !player.isSpectator && LegacyGunRefitRuntime.canOpenRefit(player.heldItemMainhand)
	}

	private fun currentPlayer(): EntityPlayerSP? = mc.player

	private fun currentGunStack(): ItemStack = currentPlayer()?.heldItemMainhand ?: ItemStack.EMPTY

	private fun currentIGun(): IGun? = IGun.getIGunOrNull(currentGunStack())

	private fun focusedSmokePreferredAttachmentType(): AttachmentType? {
		val raw = System.getProperty("tacz.focusedSmoke.refitType") ?: return null
		return AttachmentType.values().firstOrNull { type ->
			type.serializedName.equals(raw, ignoreCase = true) || type.name.equals(raw, ignoreCase = true)
		}
	}

	private fun focusedSmokePreferredAttachmentId(): ResourceLocation? {
		val raw = System.getProperty("tacz.focusedSmoke.refitAttachment") ?: return null
		return runCatching { ResourceLocation(raw.trim()) }.getOrNull()
	}

	private fun focusedSmokeTargetLaserColor(currentColor: Int): Int {
		val normalized = currentColor and 0xFFFFFF
		val magenta = 0xFF00FF
		val cyan = 0x00FFFF
		return if (colorDistanceSquared(normalized, magenta) >= colorDistanceSquared(normalized, cyan)) magenta else cyan
	}

	private fun colorDistanceSquared(first: Int, second: Int): Int {
		val dr = ((first shr 16) and 0xFF) - ((second shr 16) and 0xFF)
		val dg = ((first shr 8) and 0xFF) - ((second shr 8) and 0xFF)
		val db = (first and 0xFF) - (second and 0xFF)
		return dr * dr + dg * dg + db * db
	}

	private fun syncSelectionFromTransform() {
		val transformType = RefitTransform.getCurrentTransformType()
		if (transformType == AttachmentType.NONE) {
			selectedType = AttachmentType.NONE
			gunOverviewSelected = true
		} else {
			selectedType = transformType
			gunOverviewSelected = false
		}
	}

	private fun normalizeSelection() {
		val allowedTypes = allowedAttachmentTypes()
		if (allowedTypes.isEmpty()) {
			selectedType = AttachmentType.NONE
			gunOverviewSelected = true
			currentPage = 0
			return
		}
		if (selectedType != AttachmentType.NONE && selectedType !in allowedTypes) {
			selectedType = AttachmentType.NONE
			gunOverviewSelected = true
		}
		if (selectedType == AttachmentType.NONE) {
			gunOverviewSelected = true
		}
		currentPage = currentPage.coerceIn(0, inventoryMaxPage())
	}

	private fun allowedAttachmentTypes(): List<AttachmentType> {
		val gunStack = currentGunStack()
		val iGun = currentIGun() ?: return emptyList()
		return SLOT_DISPLAY_ORDER.filter { type -> iGun.allowAttachmentType(gunStack, type) }
	}

	private fun cycleSlot(delta: Int) {
		val allowed = allowedAttachmentTypes()
		if (allowed.isEmpty()) {
			return
		}
		val currentIndex = allowed.indexOf(selectedType)
		val nextIndex = when {
			currentIndex < 0 -> if (delta > 0) 0 else allowed.lastIndex
			else -> floorMod(currentIndex + delta, allowed.size)
		}
		changeSelectedType(allowed[nextIndex])
	}

	private fun changeSelectedType(type: AttachmentType): Boolean {
		val targetType = if (type in allowedAttachmentTypes() || type == AttachmentType.NONE) type else AttachmentType.NONE
		if (selectedType == targetType && RefitTransform.getCurrentTransformType() == targetType) {
			gunOverviewSelected = targetType == AttachmentType.NONE
			currentPage = 0
			initGui()
			return true
		}
		if (!RefitTransform.changeRefitScreenView(targetType)) {
			return false
		}
		selectedType = targetType
		gunOverviewSelected = targetType == AttachmentType.NONE
		currentPage = 0
		initGui()
		return true
	}

	private fun addTopButtons() {
		if (HIDE_GUN_PROPERTY_PANEL) {
			addButton(
				RefitFlatButton(
					BUTTON_TOGGLE_PROPERTIES,
					11,
					11,
					288,
					16,
					I18n.format("gui.tacz.gun_refit.property_diagrams.show"),
				),
			)
		} else {
			addButton(
				RefitFlatButton(
					BUTTON_FIRE_SELECT,
					14,
					14,
					12,
					12,
					"S",
					listOf(I18n.format("gui.tacz.gun_refit.property_diagrams.fire_mode.switch")),
				),
			)
			addButton(
				RefitFlatButton(
					BUTTON_TOGGLE_PROPERTIES,
					11,
					GunPropertyDiagrams.hideButtonY(),
					288,
					12,
					I18n.format("gui.tacz.gun_refit.property_diagrams.hide"),
				),
			)
		}
	}

	private fun addSlotButtons() {
		var x = width - SLOT_BAR_RIGHT_MARGIN - SLOT_SIZE
		SLOT_DISPLAY_ORDER.forEach { type ->
			val button = AttachmentSlotButton(BUTTON_SLOT_BASE + type.ordinal, x, SLOT_BAR_Y, type)
			slotButtons += button
			addButton(button)
			x -= SLOT_SIZE
		}
	}

	private fun addInventoryButtons() {
		if (selectedType == AttachmentType.NONE) {
			return
		}
		val player = currentPlayer() ?: return
		val allCandidates = compatibleCandidates(player)
		val pageStart = currentPage * CANDIDATES_PER_PAGE
		val pageItems = allCandidates.drop(pageStart).take(CANDIDATES_PER_PAGE)
		val startX = attachmentColumnLeft()
		val startY = attachmentColumnTop()

		if (currentPage > 0) {
			pageUpButton = addButton(
				TurnPageButton(
					BUTTON_PAGE_UP,
					startX,
					startY - 10,
					true,
					listOf(I18n.format("tooltip.tacz.page.previous")),
				),
			)
		}
		if (currentPage < inventoryMaxPage()) {
			pageDownButton = addButton(
				TurnPageButton(
					BUTTON_PAGE_DOWN,
					startX,
					startY + SLOT_SIZE * CANDIDATES_PER_PAGE + 2,
					false,
					listOf(I18n.format("tooltip.tacz.page.next")),
				),
			)
		}

		val iGun = currentIGun() ?: return
		val installed = iGun.getAttachment(currentGunStack(), selectedType)
		if (!installed.isEmpty) {
			slotButtons.firstOrNull { it.type == selectedType }?.let { slotButton ->
				unloadButton = addButton(UnloadButton(BUTTON_UNLOAD, slotButton.x + 5, slotButton.y + SLOT_SIZE + 2))
			}
		}

		pageItems.forEachIndexed { index, candidate ->
			val button = InventoryAttachmentButton(
				BUTTON_INVENTORY_BASE + index,
				startX,
				startY + index * SLOT_SIZE,
				candidate,
			)
			inventoryButtons += button
			addButton(button)
		}
	}

	/** 槽位转接器与外观变体的选择列表（上游 addSlotAdapterButtons / addVariantButtons） */
	private fun addOptionButtons() {
		if (selectedType == AttachmentType.NONE) {
			return
		}
		val player = currentPlayer() ?: return
		val gunStack = currentGunStack()
		val gunSlot = player.inventory.currentItem
		val type = selectedType
		val installed = currentIGun()?.getAttachment(gunStack, type) ?: return
		val installedId = IAttachment.getIAttachmentOrNull(installed)?.getAttachmentId(installed)
		val slotButton = slotButtons.firstOrNull { it.type == type } ?: return

		val adapters = SlotAdapters.available(gunStack, type)
		val adapterX = width - 30 - OPTION_WIDTH - OPTION_COLUMN_GAP
		if (adapters.isNotEmpty()) {
			val current = SlotAdapters.selected(gunStack, type)
			val options = listOf(null to null) + adapters.toList()
			addOptionColumn(adapterX, attachmentColumnTop(), options.map { (adapterId, adapter) ->
				RefitOption(
					name = optionName(adapter?.name, "gui.tacz.refit.adapter_none"),
					selected = adapterId == current,
					blockedReason = if (SlotAdapters.canSelect(gunStack, adapter, installedId)) null else "gui.tacz.refit.adapter_requires_unload",
				) {
					currentPage = 0
					TACZNetworkHandler.sendToServer(ClientMessageSetSlotAdapter(gunSlot, type, adapterId))
				}
			})
		}

		val variants = installedId?.let(AttachmentVariants::available).orEmpty()
		if (variants.isNotEmpty()) {
			val current = AttachmentVariants.get(installed)
			val variantX = if (adapters.isEmpty()) slotButton.x + SLOT_SIZE - OPTION_WIDTH else adapterX - OPTION_WIDTH - OPTION_COLUMN_GAP
			val options = listOf(null to null) + variants
			addOptionColumn(variantX, slotButton.y + SLOT_SIZE + 14, options.map { (variantId, variant) ->
				RefitOption(optionName(variant?.name, "gui.tacz.refit.variant_default"), variantId == current) {
					TACZNetworkHandler.sendToServer(ClientMessageSetAttachmentVariant(gunSlot, type, variantId))
				}
			})
		}
	}

	/** 枪包里的名称键走枪包翻译 */
	private fun optionName(packKey: String?, defaultKey: String): String =
		TACZGunPackPresentation.translatedOrRaw(TACZGunPackRuntimeRegistry.getSnapshot(), packKey ?: defaultKey).orEmpty()

	private fun addOptionColumn(x: Int, y: Int, options: List<RefitOption>) {
		options.forEachIndexed { index, option ->
			val id = BUTTON_OPTION_BASE + optionButtons.size
			optionButtons[id] = option.onSelect
			val button = RefitFlatButton(
				id,
				x,
				y + index * (OPTION_HEIGHT + OPTION_SPACING),
				OPTION_WIDTH,
				OPTION_HEIGHT,
				if (option.selected) "> ${option.name}" else option.name,
				listOfNotNull(option.blockedReason?.let { I18n.format(it) }),
			)
			button.enabled = option.blockedReason == null
			addButton(button)
		}
	}

	private fun addLaserControls() {
		val currentColor = currentEditableLaserColor() ?: return
		val hsb = Color.RGBtoHSB(
			(currentColor shr 16) and 0xFF,
			(currentColor shr 8) and 0xFF,
			currentColor and 0xFF,
			null,
		)
		hueSlider = addButton(
			ColorSliderButton(BUTTON_HUE_SLIDER, width - 140, height - 64, hsb[0].toDouble()) {
				applyLaserPreview()
			},
		)
		saturationSlider = addButton(
			ColorSliderButton(BUTTON_SATURATION_SLIDER, width - 140, height - 46, hsb[1].toDouble()) {
				applyLaserPreview()
			},
		)
	}

	/** 上游 GunPropertyDiagrams.draw */
	private fun drawPropertyDiagrams() {
		drawRect(PANEL_LEFT, PANEL_TOP, PANEL_LEFT + PANEL_WIDTH, GunPropertyDiagrams.hideButtonY(), 0xAF222222.toInt())
		val gunStack = currentGunStack()
		val fireMode = currentIGun()?.getFireMode(gunStack) ?: return
		val fireModeLine = I18n.format("gui.tacz.gun_refit.property_diagrams.fire_mode") + fireModeText(fireMode)
		var y = PANEL_TOP + 5
		TACZAsciiFontHelper.drawString(fontRenderer, fireModeLine, PANEL_LEFT + 5 + 12, y, DIAGRAM_TEXT_COLOR)
		GunPropertyDiagrams.lines(gunStack).forEach { line ->
			y += 10
			drawPropertyLine(line, y)
		}
	}

	private fun drawPropertyLine(line: GunPropertyDiagrams.Line, y: Int) {
		TACZAsciiFontHelper.drawString(fontRenderer, I18n.format(line.titleKey), PANEL_LEFT + 5, y, DIAGRAM_TEXT_COLOR)
		val barLeft = PANEL_LEFT + 83
		val barRight = barLeft + DIAGRAM_BAR_WIDTH
		val baseEnd = barLeft + (DIAGRAM_BAR_WIDTH * line.basePercent).toInt()
		val modifiedEnd = (baseEnd + (DIAGRAM_BAR_WIDTH * line.deltaPercent).toInt()).coerceIn(barLeft, barRight)
		drawRect(barLeft, y + 2, barRight, y + 6, 0xFF000000.toInt())
		drawRect(barLeft, y + 2, baseEnd, y + 6, 0xFFFFFFFF.toInt())
		if (modifiedEnd != baseEnd) {
			val color = if (line.improved) 0xFF55FF55.toInt() else 0xFFFF5555.toInt()
			drawRect(minOf(baseEnd, modifiedEnd), y + 2, maxOf(baseEnd, modifiedEnd), y + 6, color)
		}
		TACZAsciiFontHelper.drawString(fontRenderer, line.text, PANEL_LEFT + 210, y, DIAGRAM_TEXT_COLOR)
	}

	private fun renderHoveredTooltips(mouseX: Int, mouseY: Int) {
		buttonList.asSequence()
			.filterIsInstance<RefitTooltipButton>()
			.firstOrNull { it.contains(mouseX, mouseY) && it.tooltipLines.isNotEmpty() }
			?.let {
				TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, it.tooltipLines, Runnable { drawHoveringText(it.tooltipLines, mouseX, mouseY) })
				return
			}

		slotButtons.firstOrNull { it.contains(mouseX, mouseY) }?.let { button ->
			val stack = button.displayedAttachment()
			if (!stack.isEmpty) {
				val tooltipFlag = if (mc.gameSettings.advancedItemTooltips) ITooltipFlag.TooltipFlags.ADVANCED else ITooltipFlag.TooltipFlags.NORMAL
				val tooltipLines = stack.getTooltip(mc.player, tooltipFlag)
				TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, tooltipLines, Runnable { renderToolTip(stack, mouseX, mouseY) })
			}
			return
		}

		inventoryButtons.firstOrNull { it.contains(mouseX, mouseY) }?.let { button ->
			val lines = buildCandidateTooltip(button.candidate)
			TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, lines, Runnable { drawHoveringText(lines, mouseX, mouseY) })
			return
		}
	}

	private fun buildCandidateTooltip(candidate: RefitCandidate): List<String> {
		val player = currentPlayer()
		val lines = candidate.stack.getTooltip(player, ITooltipFlag.TooltipFlags.NORMAL).toMutableList()
		if (lines.isNotEmpty() && isBuiltinOemCandidate(candidate)) {
			lines[0] = lines[0] + I18n.format("gui.tacz.refit.builtin_suffix")
		}
		lines += GunPropertyDiagrams.compare(currentGunStack(), buildPreviewGunStack(candidate.stack))
		return lines
	}

	private fun buildPreviewGunStack(attachmentStack: ItemStack): ItemStack {
		val gunStack = currentGunStack()
		val iGun = currentIGun() ?: return gunStack
		if (selectedType == AttachmentType.NONE || !iGun.allowAttachment(gunStack, attachmentStack)) {
			return gunStack
		}
		val preview = gunStack.copy()
		iGun.installAttachment(preview, attachmentStack.copy())
		return preview
	}

	private fun compatibleCandidates(player: EntityPlayerSP, type: AttachmentType = selectedType): List<RefitCandidate> {
		if (type == AttachmentType.NONE) {
			return emptyList()
		}
		val gunStack = currentGunStack()
		val slots = (0 until player.inventory.sizeInventory)
			.asSequence()
			.filter { slotIndex -> slotIndex != player.inventory.currentItem }
			.map { slotIndex -> LegacyRefitInventorySlot(slotIndex, player.inventory.getStackInSlot(slotIndex)) }
			.toList()
		val inventoryCandidates = LegacyGunRefitRuntime.compatibleInventorySlots(gunStack, type, slots)
			.map { slot -> RefitCandidate(stack = slot.stack, inventorySlotIndex = slot.slotIndex) }
		// 原厂（OEM）配件不需要物品，直接列在背包候选之后（上游 1.2.0）
		val shownIds = inventoryCandidates.mapNotNull { candidateAttachmentId(it) }.toSet()
		val candidates = inventoryCandidates + LegacyGunRefitRuntime.virtualOemAttachments(gunStack, type, shownIds)
			.map { stack -> RefitCandidate(stack = stack) }
		// 标注为内置原厂配件的排在最前，其余保持原有顺序
		return candidates.sortedBy { candidate -> if (isBuiltinOemCandidate(candidate)) 0 else 1 }
	}

	private fun candidateAttachmentId(candidate: RefitCandidate): ResourceLocation? =
		(candidate.stack.item as? IAttachment)?.getAttachmentId(candidate.stack)

	private fun isBuiltinOemCandidate(candidate: RefitCandidate): Boolean =
		candidateAttachmentId(candidate)?.let(VirtualOemAttachment::isBuiltinAttachment) ?: false

	private fun sendInstallCandidate(player: EntityPlayerSP, candidate: RefitCandidate): ResourceLocation? {
		val attachmentId = candidateAttachmentId(candidate) ?: return null
		val slotIndex = candidate.inventorySlotIndex
		val message = if (slotIndex != null) {
			ClientMessageRefitGun(slotIndex, player.inventory.currentItem, selectedType)
		} else {
			ClientMessageInstallVirtualAttachment(player.inventory.currentItem, selectedType, attachmentId)
		}
		TACZClientGunSoundCoordinator.playRefitSound(candidate.stack, player, SoundManager.INSTALL_SOUND)
		TACZNetworkHandler.sendToServer(message)
		return attachmentId
	}

	private fun inventoryMaxPage(): Int {
		val player = currentPlayer() ?: return 0
		val total = compatibleCandidates(player).size
		return ((total - 1).coerceAtLeast(0)) / CANDIDATES_PER_PAGE
	}

	private fun tryUnloadSelectedAttachment() {
		val player = currentPlayer() ?: return
		val gunStack = currentGunStack()
		val iGun = currentIGun() ?: return
		val attachment = iGun.getAttachment(gunStack, selectedType)
		if (attachment.isEmpty) {
			return
		}
		// 原厂（OEM）配件拆下后直接消失，不需要背包空位
		if (!VirtualOemAttachment.isMarked(attachment) && player.inventory.getFirstEmptyStack() == -1) {
			player.sendMessage(TextComponentTranslation("gui.tacz.gun_refit.unload.no_space"))
			return
		}
		TACZClientGunSoundCoordinator.playRefitSound(attachment, player, SoundManager.UNINSTALL_SOUND)
		TACZNetworkHandler.sendToServer(ClientMessageUnloadAttachment(player.inventory.currentItem, selectedType))
	}

	private fun currentLaserConfig(): TACZAttachmentLaserConfigDefinition? {
		val gunStack = currentGunStack()
		val iGun = currentIGun() ?: return null
		val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
		if (selectedType == AttachmentType.NONE) {
			return TACZGunPackPresentation.resolveGunLaserConfig(snapshot, iGun.getGunId(gunStack))
		}
		val attachment = iGun.getAttachment(gunStack, selectedType)
		val iAttachment = IAttachment.getIAttachmentOrNull(attachment) ?: return null
		return TACZGunPackPresentation.resolveAttachmentLaserConfig(snapshot, iAttachment.getAttachmentId(attachment))
	}

	private fun currentEditableLaserColor(): Int? {
		val config = currentLaserConfig()?.takeIf(TACZAttachmentLaserConfigDefinition::canEdit) ?: return null
		val gunStack = currentGunStack()
		val iGun = currentIGun() ?: return null
		if (selectedType == AttachmentType.NONE) {
			return if (iGun.hasCustomLaserColor(gunStack)) iGun.getLaserColor(gunStack) else config.defaultColor
		}
		val attachment = iGun.getAttachment(gunStack, selectedType)
		val iAttachment = IAttachment.getIAttachmentOrNull(attachment) ?: return null
		return if (iAttachment.hasCustomLaserColor(attachment)) iAttachment.getLaserColor(attachment) else config.defaultColor
	}

	private fun applyLaserPreview() {
		val gunStack = currentGunStack()
		val iGun = currentIGun() ?: return
		val hue = hueSlider?.sliderValue ?: return
		val saturation = saturationSlider?.sliderValue ?: return
		val color = Color.HSBtoRGB(hue.toFloat(), saturation.toFloat(), 1.0f)
		if (selectedType == AttachmentType.NONE) {
			iGun.setLaserColor(gunStack, color)
			return
		}
		val attachment = iGun.getAttachment(gunStack, selectedType)
		val iAttachment = IAttachment.getIAttachmentOrNull(attachment) ?: return
		iAttachment.setLaserColor(attachment, color)
		iGun.installAttachment(gunStack, attachment)
	}

	private fun attachmentTypeLabel(type: AttachmentType): String {
		return if (type == AttachmentType.NONE) {
			I18n.format("tooltip.tacz.attachment.none")
		} else {
			I18n.format("tooltip.tacz.attachment.${type.serializedName}")
		}
	}

	private fun fireModeText(fireMode: FireMode): String {
		val key = when (fireMode) {
			FireMode.AUTO -> "gui.tacz.gun_refit.property_diagrams.auto"
			FireMode.BURST -> "gui.tacz.gun_refit.property_diagrams.burst"
			FireMode.SEMI -> "gui.tacz.gun_refit.property_diagrams.semi"
			FireMode.UNKNOWN -> "gui.tacz.gun_refit.property_diagrams.unknown"
		}
		return I18n.format(key)
	}

	private fun attachmentColumnLeft(): Int = width - 30

	private fun attachmentColumnTop(): Int = 50

	private fun isMouseInAttachmentPanel(mouseX: Int, mouseY: Int): Boolean =
		mouseX in attachmentColumnLeft() until (attachmentColumnLeft() + SLOT_SIZE) &&
			mouseY in (attachmentColumnTop() - 10) until (attachmentColumnTop() + SLOT_SIZE * CANDIDATES_PER_PAGE + 10)

	private fun isMouseInSlotBar(mouseX: Int, mouseY: Int): Boolean {
		val left = width - SLOT_BAR_RIGHT_MARGIN - SLOT_SIZE * SLOT_DISPLAY_ORDER.size
		val right = width - SLOT_BAR_RIGHT_MARGIN
		return mouseX in left until right && mouseY in SLOT_BAR_Y until (SLOT_BAR_Y + SLOT_SIZE)
	}

	private fun captureAndApplyViewFocusLock() {
		val player = currentPlayer() ?: return
		if (originalThirdPersonView == null) {
			originalThirdPersonView = mc.gameSettings.thirdPersonView
		}
		mc.gameSettings.thirdPersonView = 0
		if (lockedYaw == null || lockedPitch == null) {
			lockedYaw = player.rotationYaw
			lockedPitch = player.rotationPitch
		}
		enforceViewAndInputFocusLock()
	}

	private fun enforceViewAndInputFocusLock() {
		val player = currentPlayer()
		val yaw = lockedYaw
		val pitch = lockedPitch
		if (player != null && yaw != null && pitch != null) {
			player.rotationYaw = yaw
			player.prevRotationYaw = yaw
			player.rotationYawHead = yaw
			player.renderYawOffset = yaw
			player.rotationPitch = pitch
			player.prevRotationPitch = pitch
		}
		releaseGameplayKeys()
	}

	private fun restoreViewFocusLock() {
		originalThirdPersonView?.let { mc.gameSettings.thirdPersonView = it }
		originalThirdPersonView = null
		lockedYaw = null
		lockedPitch = null
		releaseGameplayKeys()
	}

	private fun releaseGameplayKeys() {
		setKeyReleased(mc.gameSettings.keyBindForward)
		setKeyReleased(mc.gameSettings.keyBindBack)
		setKeyReleased(mc.gameSettings.keyBindLeft)
		setKeyReleased(mc.gameSettings.keyBindRight)
		setKeyReleased(mc.gameSettings.keyBindJump)
		setKeyReleased(mc.gameSettings.keyBindSneak)
		setKeyReleased(mc.gameSettings.keyBindSprint)
		setKeyReleased(mc.gameSettings.keyBindAttack)
		setKeyReleased(mc.gameSettings.keyBindUseItem)
	}

	private fun setKeyReleased(binding: KeyBinding?) {
		if (binding == null) {
			return
		}
		KeyBinding.setKeyBindState(binding.keyCode, false)
	}

	private fun drawGuiStackIcon(stack: ItemStack, x: Int, y: Int) {
		if (drawAttachmentSlotTexture(stack, x, y)) {
			return
		}
		RenderHelper.enableGUIStandardItemLighting()
		itemRender.renderItemAndEffectIntoGUI(stack, x, y)
		TACZAsciiFontHelper.renderItemOverlayIntoGUI(itemRender, fontRenderer, stack, x, y, null)
		RenderHelper.disableStandardItemLighting()
	}

	private fun drawAttachmentSlotTexture(stack: ItemStack, x: Int, y: Int): Boolean {
		val iAttachment = stack.item as? IAttachment ?: return false
		val attachmentId = iAttachment.getAttachmentId(stack)
		val slotTextureId = TACZClientAssetManager.getAttachmentIndex(attachmentId)?.slotTexture ?: return false
		val slotTexture = TACZClientAssetManager.getTextureLocation(slotTextureId) ?: return false
		mc.textureManager.bindTexture(slotTexture)
		GlStateManager.disableLighting()
		GlStateManager.enableBlend()
		GlStateManager.enableAlpha()
		GlStateManager.tryBlendFuncSeparate(
			GlStateManager.SourceFactor.SRC_ALPHA,
			GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
			GlStateManager.SourceFactor.ONE,
			GlStateManager.DestFactor.ZERO,
		)
		GlStateManager.color(1f, 1f, 1f, 1f)
		drawScaledTextureRegion(
			x = x,
			y = y,
			width = 16,
			height = 16,
			u = 0,
			v = 0,
			regionWidth = 16,
			regionHeight = 16,
			textureWidth = 16,
			textureHeight = 16,
		)
		GlStateManager.color(1f, 1f, 1f, 1f)
		return true
	}

	private fun drawScaledTextureRegion(
		x: Int,
		y: Int,
		width: Int,
		height: Int,
		u: Int,
		v: Int,
		regionWidth: Int,
		regionHeight: Int,
		textureWidth: Int,
		textureHeight: Int,
	) {
		val uv = TACZGuiTextureUv.region(u, v, regionWidth, regionHeight, textureWidth, textureHeight)
		val tessellator = Tessellator.getInstance()
		val buffer = tessellator.buffer
		buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX)
		buffer.pos(x.toDouble(), (y + height).toDouble(), zLevel.toDouble()).tex(uv.minU.toDouble(), uv.maxV.toDouble()).endVertex()
		buffer.pos((x + width).toDouble(), (y + height).toDouble(), zLevel.toDouble()).tex(uv.maxU.toDouble(), uv.maxV.toDouble()).endVertex()
		buffer.pos((x + width).toDouble(), y.toDouble(), zLevel.toDouble()).tex(uv.maxU.toDouble(), uv.minV.toDouble()).endVertex()
		buffer.pos(x.toDouble(), y.toDouble(), zLevel.toDouble()).tex(uv.minU.toDouble(), uv.minV.toDouble()).endVertex()
		tessellator.draw()
	}

	private fun floorMod(value: Int, mod: Int): Int {
		val remainder = value % mod
		return if (remainder < 0) remainder + mod else remainder
	}

	private data class RefitCandidate(
		val stack: ItemStack,
		/** 背包槽位；为空时是原厂（OEM）配件，不消耗物品，由服务端生成 */
		val inventorySlotIndex: Int? = null,
	)

	/** 转接器 / 变体列表中的一项；[blockedReason] 不为空时按钮不可用并显示该提示 */
	private class RefitOption(
		val name: String,
		val selected: Boolean,
		val blockedReason: String? = null,
		val onSelect: () -> Unit,
	)

	private interface RefitTooltipButton {
		val tooltipLines: List<String>
		fun contains(mouseX: Int, mouseY: Int): Boolean
	}

	private inner class AttachmentSlotButton(id: Int, x: Int, y: Int, val type: AttachmentType) : GuiButton(id, x, y, SLOT_SIZE, SLOT_SIZE, "") {
		override fun drawButton(mc: Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
			if (!visible) {
				return
			}
			hovered = contains(mouseX, mouseY)
			GlStateManager.enableBlend()
			GlStateManager.tryBlendFuncSeparate(
				GlStateManager.SourceFactor.SRC_ALPHA,
				GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
				GlStateManager.SourceFactor.ONE,
				GlStateManager.DestFactor.ZERO,
			)
			GlStateManager.color(1f, 1f, 1f, 1f)
			mc.textureManager.bindTexture(TACZ_REFIT_SLOT_TEXTURE)
			if (hovered || selectedType == type) {
				Gui.drawModalRectWithCustomSizedTexture(x, y, 0f, 0f, width, height, SLOT_SIZE.toFloat(), SLOT_SIZE.toFloat())
			} else {
				Gui.drawModalRectWithCustomSizedTexture(x + 1, y + 1, 1f, 1f, width - 2, height - 2, SLOT_SIZE.toFloat(), SLOT_SIZE.toFloat())
			}
			val displayStack = displayedAttachment()
			if (!displayStack.isEmpty) {
				drawGuiStackIcon(displayStack, x + 1, y + 1)
			} else {
				mc.textureManager.bindTexture(TACZ_REFIT_SLOT_ICONS_TEXTURE)
				GlStateManager.disableLighting()
				GlStateManager.color(1f, 1f, 1f, if (isAllowed()) 0.96f else 0.72f)
				drawScaledTextureRegion(
					x + 2,
					y + 2,
					SLOT_ICON_DRAW_SIZE,
					SLOT_ICON_DRAW_SIZE,
					slotIconU(type, isAllowed()),
					0,
					SLOT_ICON_UV_SIZE,
					SLOT_ICON_UV_SIZE,
					SLOT_ICON_TEXTURE_WIDTH,
					SLOT_ICON_UV_SIZE,
				)
				GlStateManager.color(1f, 1f, 1f, 1f)
			}
			if (hovered) {
				TACZAsciiFontHelper.drawCenteredStringWithShadow(fontRenderer, attachmentTypeLabel(type), x + width / 2, y + if (!displayStack.isEmpty && selectedType == type) 30 else 20, 0xFFFFFF)
			}
		}

		fun displayedAttachment(): ItemStack = LegacyGunRefitRuntime.displayedAttachment(currentGunStack(), type)

		fun isAllowed(): Boolean = type in allowedAttachmentTypes()

		fun contains(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
	}

	private inner class InventoryAttachmentButton(
		id: Int,
		x: Int,
		y: Int,
		val candidate: RefitCandidate,
	) : GuiButton(id, x, y, SLOT_SIZE, SLOT_SIZE, "") {
		override fun drawButton(mc: Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
			if (!visible) {
				return
			}
			hovered = contains(mouseX, mouseY)
			GlStateManager.enableBlend()
			GlStateManager.tryBlendFuncSeparate(
				GlStateManager.SourceFactor.SRC_ALPHA,
				GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
				GlStateManager.SourceFactor.ONE,
				GlStateManager.DestFactor.ZERO,
			)
			GlStateManager.color(1f, 1f, 1f, 1f)
			mc.textureManager.bindTexture(TACZ_REFIT_SLOT_TEXTURE)
			if (hovered) {
				Gui.drawModalRectWithCustomSizedTexture(x, y, 0f, 0f, width, height, SLOT_SIZE.toFloat(), SLOT_SIZE.toFloat())
			} else {
				Gui.drawModalRectWithCustomSizedTexture(x + 1, y + 1, 1f, 1f, width - 2, height - 2, SLOT_SIZE.toFloat(), SLOT_SIZE.toFloat())
			}
			drawGuiStackIcon(candidate.stack, x + 1, y + 1)
		}

		fun contains(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
	}

	private inner class RefitFlatButton(
		id: Int,
		x: Int,
		y: Int,
		width: Int,
		height: Int,
		displayString: String,
		override val tooltipLines: List<String> = emptyList(),
	) : GuiButton(id, x, y, width, height, displayString), RefitTooltipButton {
		override fun drawButton(mc: Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
			if (!visible) {
				return
			}
			hovered = contains(mouseX, mouseY)
			drawRect(x, y, x + width, y + height, 0xAF222222.toInt())
			if (hovered) {
				val border = 0xFFF3EFE0.toInt()
				drawHorizontalLine(x, x + width - 1, y, border)
				drawHorizontalLine(x, x + width - 1, y + height - 1, border)
				drawVerticalLine(x, y, y + height - 1, border)
				drawVerticalLine(x + width - 1, y, y + height - 1, border)
			}
			GuiDrawing.drawScrollingString(fontRenderer, displayString, x + 2, y, x + width - 2, y + height, 0xF3EFE0)
		}

		override fun contains(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
	}

	private inner class UnloadButton(id: Int, x: Int, y: Int) : GuiButton(id, x, y, 8, 8, ""), RefitTooltipButton {
		override val tooltipLines: List<String> = listOf(I18n.format("tooltip.tacz.refit.unload"))

		override fun drawButton(mc: Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
			if (!visible) {
				return
			}
			hovered = contains(mouseX, mouseY)
			GlStateManager.color(1f, 1f, 1f, 1f)
			mc.textureManager.bindTexture(TACZ_REFIT_UNLOAD_TEXTURE)
			val u = if (hovered) 0f else 80f
			drawScaledCustomSizeModalRect(x, y, u, 0f, 80, 80, width, height, 160f, 80f)
		}

		override fun contains(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
	}

	private inner class TurnPageButton(
		id: Int,
		x: Int,
		y: Int,
		private val upPage: Boolean,
		override val tooltipLines: List<String>,
	) : GuiButton(id, x, y, 18, 8, ""), RefitTooltipButton {
		override fun drawButton(mc: Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
			if (!visible) {
				return
			}
			hovered = contains(mouseX, mouseY)
			GlStateManager.color(1f, 1f, 1f, 1f)
			mc.textureManager.bindTexture(TACZ_REFIT_TURN_PAGE_TEXTURE)
			val yOffset = if (upPage) 0 else 80
			if (hovered) {
				drawModalRectWithCustomSizedTexture(x, y, 0f, yOffset.toFloat(), width, height, 180f, 160f)
			} else {
				drawModalRectWithCustomSizedTexture(x + 1, y + 1, 10f, (yOffset + 10).toFloat(), width - 2, height - 2, 180f, 160f)
			}
		}

		override fun contains(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
	}

	/** 上游 LaserColorSlider（ForgeSlider）：原版样式滑块，步长 0.01，中间显示数值 */
	private inner class ColorSliderButton(
		id: Int,
		x: Int,
		y: Int,
		value: Double,
		private val onValueChanged: () -> Unit,
	) : GuiButton(id, x, y, 120, 16, "") {
		var sliderValue: Double = value.coerceIn(0.0, 1.0)
			private set
		private var dragging: Boolean = false

		override fun drawButton(mc: Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
			if (!visible) {
				return
			}
			hovered = contains(mouseX, mouseY)
			if (dragging) {
				updateValue(mouseX)
			}
			GlStateManager.color(1f, 1f, 1f, 1f)
			GuiUtils.drawContinuousTexturedBox(BUTTON_TEXTURES, x, y, 0, 46, width, height, 200, 20, 2, 3, 2, 2, zLevel)
			val handleV = if (hovered || dragging) 86 else 66
			val handleX = x + (sliderValue * (width - HANDLE_WIDTH)).toInt()
			GuiUtils.drawContinuousTexturedBox(BUTTON_TEXTURES, handleX, y, 0, handleV, HANDLE_WIDTH, height, 200, 20, 2, 3, 2, 2, zLevel)
			val text = String.format(Locale.ROOT, "%.2f", sliderValue)
			TACZAsciiFontHelper.drawCenteredStringWithShadow(fontRenderer, text, x + width / 2, y + (height - 8) / 2, 0xFFFFFF)
		}

		override fun mousePressed(mc: Minecraft, mouseX: Int, mouseY: Int): Boolean {
			val pressed = super.mousePressed(mc, mouseX, mouseY)
			if (pressed) {
				dragging = true
				updateValue(mouseX)
			}
			return pressed
		}

		override fun mouseReleased(mouseX: Int, mouseY: Int) {
			dragging = false
			super.mouseReleased(mouseX, mouseY)
		}

		fun setSliderValue(value: Double, notify: Boolean = true) {
			sliderValue = value.coerceIn(0.0, 1.0)
			if (notify) {
				onValueChanged()
			}
		}

		private fun updateValue(mouseX: Int) {
			val raw = (mouseX - (x + HANDLE_WIDTH / 2)).toDouble() / (width - HANDLE_WIDTH).toDouble()
			val snapped = Math.round(raw.coerceIn(0.0, 1.0) * 100.0) / 100.0
			if (snapped != sliderValue) {
				setSliderValue(snapped)
			}
		}

		private fun contains(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
	}

	private companion object {
		private const val BUTTON_TOGGLE_PROPERTIES: Int = 1
		private const val BUTTON_FIRE_SELECT: Int = 2
		private const val BUTTON_PAGE_UP: Int = 4
		private const val BUTTON_PAGE_DOWN: Int = 5
		private const val BUTTON_UNLOAD: Int = 6
		private const val BUTTON_HUE_SLIDER: Int = 7
		private const val BUTTON_SATURATION_SLIDER: Int = 8
		private const val BUTTON_SLOT_BASE: Int = 1000
		private const val BUTTON_INVENTORY_BASE: Int = 2000
		private const val BUTTON_OPTION_BASE: Int = 3000

		private const val OPTION_WIDTH: Int = 78
		private const val OPTION_HEIGHT: Int = 12
		private const val OPTION_SPACING: Int = 1
		private const val OPTION_COLUMN_GAP: Int = 4

		private const val CANDIDATES_PER_PAGE: Int = 8
		private const val SLOT_SIZE: Int = 18
		private const val SLOT_ICON_UV_SIZE: Int = 32
		private const val SLOT_ICON_DRAW_SIZE: Int = 14
		private const val SLOT_ICON_TEXTURE_WIDTH: Int = SLOT_ICON_UV_SIZE * 7

		private const val PANEL_LEFT: Int = 11
		private const val PANEL_TOP: Int = 11
		private const val PANEL_WIDTH: Int = 288
		private const val DIAGRAM_BAR_WIDTH: Int = 120
		private const val DIAGRAM_TEXT_COLOR: Int = 0xCCCCCC
		private const val HANDLE_WIDTH: Int = 8

		private const val SLOT_BAR_Y: Int = 10
		private const val SLOT_BAR_RIGHT_MARGIN: Int = 12

		private val SLOT_DISPLAY_ORDER: List<AttachmentType> = listOf(
			AttachmentType.SCOPE,
			AttachmentType.MUZZLE,
			AttachmentType.STOCK,
			AttachmentType.GRIP,
			AttachmentType.LASER,
			AttachmentType.EXTENDED_MAG,
		)

		private val TACZ_REFIT_SLOT_TEXTURE: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "textures/gui/refit_slot.png")
		private val TACZ_REFIT_SLOT_ICONS_TEXTURE: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "textures/gui/refit_slot_icons.png")
		private val TACZ_REFIT_TURN_PAGE_TEXTURE: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "textures/gui/refit_turn_page.png")
		private val TACZ_REFIT_UNLOAD_TEXTURE: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "textures/gui/refit_unload.png")

		private var HIDE_GUN_PROPERTY_PANEL: Boolean = true

		private fun slotIconU(type: AttachmentType, allowed: Boolean): Int {
			if (!allowed) {
				return SLOT_ICON_UV_SIZE * 6
			}
			return when (type) {
				AttachmentType.GRIP -> SLOT_ICON_UV_SIZE * 0
				AttachmentType.LASER -> SLOT_ICON_UV_SIZE * 1
				AttachmentType.MUZZLE -> SLOT_ICON_UV_SIZE * 2
				AttachmentType.SCOPE -> SLOT_ICON_UV_SIZE * 3
				AttachmentType.STOCK -> SLOT_ICON_UV_SIZE * 4
				AttachmentType.EXTENDED_MAG -> SLOT_ICON_UV_SIZE * 5
				AttachmentType.NONE -> SLOT_ICON_UV_SIZE * 6
			}
		}
	}
}
