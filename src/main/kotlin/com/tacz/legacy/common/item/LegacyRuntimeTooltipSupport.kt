package com.tacz.legacy.common.item

import com.google.gson.JsonObject
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.BoltType
import com.tacz.legacy.common.resource.GunCombatData
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.TACZAmmoIndexDefinition
import com.tacz.legacy.common.resource.TACZAttachmentIndexDefinition
import com.tacz.legacy.common.resource.TACZBlockIndexDefinition
import com.tacz.legacy.common.resource.TACZGunIndexDefinition
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZGunPropertyResolver
import com.tacz.legacy.common.resource.SnapshotScopedCache
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.TextFormatting
import net.minecraft.util.text.translation.I18n
import java.text.DecimalFormat
import java.util.Locale

internal object LegacyRuntimeTooltipSupport {
    internal const val ATTACHMENT_ID_TAG: String = "AttachmentId"
    internal const val BLOCK_ID_TAG: String = "BlockId"
    internal const val GUN_DISPLAY_ID_TAG: String = "GunDisplayId"
    internal const val GUN_HEAT_AMOUNT_TAG: String = "HeatAmount"

    private val DAMAGE_FORMAT: DecimalFormat = DecimalFormat("0.##")
    private val PERCENT_FORMAT: DecimalFormat = DecimalFormat("0.##%")
    private val PERCENT_D1_FORMAT: DecimalFormat = DecimalFormat("0.#%")
    private val AMMO_PERCENT_FORMAT: DecimalFormat = DecimalFormat("0%")
    private const val GUN_DESCRIPTION_MAX_LINES: Int = 3
    private const val GUN_DESCRIPTION_WRAP_WIDTH: Int = 300
    private const val AMMO_ICON_INDENT: Int = 20

    /** 客户端注入：按像素宽度折行（服务端与单元测试只按换行符拆分）。 */
    @Volatile
    internal var wrapText: (String, Int) -> List<String> = { text, _ -> text.lines() }

    /** 客户端注入：改装键当前绑定的按键名。 */
    @Volatile
    internal var refitKeyName: () -> String = { "Z" }

    /** 客户端注入：按当前字体计算文字宽度（像素），用来给要补画图标的行留出空白。 */
    @Volatile
    internal var textWidth: (String) -> Int = { text -> (TextFormatting.getTextWithoutFormattingCodes(text) ?: text).length * 6 }

    /** 客户端注入：Shift 是否按下（上游 Screen.hasShiftDown）。 */
    @Volatile
    internal var shiftDown: () -> Boolean = { false }

    private const val BUILTIN_ATTACHMENT_TOOLTIP_KEY: String = "tooltip.tacz.attachment.builtin"

    private val supportGunCache = SnapshotScopedCache<ResourceLocation, List<ResourceLocation>>()

    /** 配件属性修改文本：上游在加载时由 initComponents 算一次，这里按数据版本缓存，避免每帧重新求值。 */
    private val modifierLineCache = SnapshotScopedCache<Pair<ResourceLocation, Int>, List<AttachmentModifierTooltip.Line>>()

    internal data class HeatInfo(
        val current: Float,
        val max: Float,
        val locked: Boolean,
    )

    private data class IndexedTooltipEntry(
        val id: ResourceLocation,
        val name: String,
        val tooltip: String?,
    )

    internal fun resolveDisplayName(stack: ItemStack, fallback: String): String {
        if (stack.isEmpty) {
            return fallback
        }
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val resolved = when (val item = stack.item) {
            is IGun -> {
                val gunId = item.getGunId(stack)
                snapshot.guns[gunId]?.index?.name
            }
            else -> resolveIndexedEntry(stack)?.name
        }
        return resolved?.let(::localizeOrRaw)?.takeIf { it.isNotBlank() } ?: fallback
    }

    internal fun appendTooltip(stack: ItemStack, tooltip: MutableList<String>, advanced: Boolean): Unit {
        if (stack.isEmpty) {
            return
        }
        when (val item = stack.item) {
            is IGun -> appendGunTooltip(stack, item, tooltip, advanced)
            is IAmmoBox -> {
                appendAmmoBoxTooltip(stack, item, tooltip)
                appendIdLine(advanced, tooltip, resolveAmmoId(stack))
            }
            else -> {
                appendIndexedTooltip(resolveIndexedEntry(stack), tooltip)
                appendIdLine(advanced, tooltip, resolveGenericId(stack))
            }
        }
    }

    internal fun getCurrentAmmoWithBarrel(stack: ItemStack, iGun: IGun, gunData: GunCombatData): Int {
        val barrelAmmo = if (iGun.hasBulletInBarrel(stack) && gunData.boltType != BoltType.OPEN_BOLT) 1 else 0
        return iGun.getCurrentAmmoCount(stack) + barrelAmmo
    }

    internal fun getMaxAmmoWithBarrel(gunData: GunCombatData): Int {
        return gunData.ammoAmount + if (gunData.boltType == BoltType.OPEN_BOLT) 0 else 1
    }

    internal fun getMaxAmmoWithBarrel(stack: ItemStack, gunData: GunCombatData): Int {
        val capacity = LegacyGunRefitRuntime.computeAmmoCapacity(stack).coerceAtLeast(gunData.ammoAmount)
        return capacity + if (gunData.boltType == BoltType.OPEN_BOLT) 0 else 1
    }

    internal fun countInventoryAmmo(player: EntityPlayer, gunStack: ItemStack): Int {
        val iGun = gunStack.item as? IGun ?: return 0
        if (iGun.useDummyAmmo(gunStack)) {
            return iGun.getDummyAmmoAmount(gunStack)
        }
        var total = 0
        for (slot in 0 until player.inventory.sizeInventory) {
            val inventoryStack = player.inventory.getStackInSlot(slot)
            if (inventoryStack.isEmpty) {
                continue
            }
            val ammo = inventoryStack.item as? IAmmo
            if (ammo != null && ammo.isAmmoOfGun(gunStack, inventoryStack)) {
                total += inventoryStack.count
                continue
            }
            val ammoBox = inventoryStack.item as? IAmmoBox
            if (ammoBox != null && ammoBox.isAmmoBoxOfGun(gunStack, inventoryStack)) {
                if (ammoBox.isAllTypeCreative(inventoryStack) || ammoBox.isCreative(inventoryStack)) {
                    return 9999
                }
                total += ammoBox.getAmmoCount(inventoryStack)
            }
        }
        return total.coerceAtMost(9999)
    }

    internal fun resolveHeatInfo(stack: ItemStack, gunId: ResourceLocation, iGun: IGun): HeatInfo? {
        val raw = TACZGunPackRuntimeRegistry.getSnapshot().guns[gunId]?.data?.raw ?: return null
        val heat = raw.get("heat")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val max = heat.floatValue("max")
        if (max <= 0f) {
            return null
        }
        val current = (stack.tagCompound?.getFloat(GUN_HEAT_AMOUNT_TAG) ?: 0f).coerceAtLeast(0f)
        return HeatInfo(current = current, max = max, locked = iGun.isOverheatLocked(stack))
    }

    internal fun resolveGunDisplayId(stack: ItemStack, iGun: IGun? = stack.item as? IGun): ResourceLocation? {
        val gun = iGun ?: return null
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val fallbackDisplayId = TACZGunPackPresentation.resolveGunDisplayId(snapshot, gun.getGunId(stack))
        val rawDisplayId = stack.tagCompound
            ?.getString(GUN_DISPLAY_ID_TAG)
            ?.takeIf { it.isNotBlank() }
            ?.let(::safeResourceLocation)

        return when {
            rawDisplayId == null || rawDisplayId == DefaultAssets.DEFAULT_GUN_DISPLAY_ID -> fallbackDisplayId
            snapshot.gunDisplays.containsKey(rawDisplayId) -> rawDisplayId
            else -> fallbackDisplayId
        }
    }

    internal fun isContinuousBurst(gunId: ResourceLocation): Boolean {
        val raw = TACZGunPackRuntimeRegistry.getSnapshot().guns[gunId]?.data?.raw ?: return false
        val burst = raw.get("burst_data")?.takeIf { it.isJsonObject }?.asJsonObject ?: return false
        return burst.booleanValue("continuous_shoot")
    }

    /**
     * 枪械提示，结构与上游 ClientGunTooltip 一致：
     * 描述（最多 3 行）→ 弹药 → 等级/类型/伤害 → 穿甲/爆头/移速 → 改装键提示 → 枪包名。
     */
    private fun appendGunTooltip(stack: ItemStack, iGun: IGun, tooltip: MutableList<String>, advanced: Boolean): Unit {
        val gunId = iGun.getGunId(stack)
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val loadedGun = snapshot.guns[gunId]
        val gunData = GunDataAccessor.getGunData(gunId)
        if (loadedGun == null || gunData == null) {
            appendIdLine(advanced, tooltip, gunId)
            return
        }
        val hideFlags = GunTooltipPart.getHideFlags(stack)
        val displayRaw = resolveGunDisplayId(stack, iGun)?.let(snapshot.gunDisplays::get)?.raw

        if (!isHidden(hideFlags, GunTooltipPart.DESCRIPTION)) {
            appendWrappedDescription(tooltip, loadedGun.index.tooltip)
        }
        if (!isHidden(hideFlags, GunTooltipPart.AMMO_INFO)) {
            appendGunAmmoInfo(stack, iGun, gunData, displayRaw, tooltip)
        }
        val showBase = !isHidden(hideFlags, GunTooltipPart.BASE_INFO)
        val showExtra = !isHidden(hideFlags, GunTooltipPart.EXTRA_DAMAGE_INFO)
        if (showBase || showExtra) {
            val stats = TACZGunPropertyResolver.resolveTooltipStats(stack, iGun, gunData)
            if (showBase) {
                appendGunBaseInfo(loadedGun.index, stats, displayRaw, tooltip)
            }
            if (showExtra) {
                appendExtraDamageInfo(stats, tooltip)
            }
        }
        if (!isHidden(hideFlags, GunTooltipPart.UPGRADES_TIP)) {
            val keyName = refitKeyName().uppercase(Locale.ENGLISH)
            tooltip += "${TextFormatting.YELLOW}${TextFormatting.ITALIC}" +
                localizedFormattedLabel("tooltip.tacz.gun.tips", "<<< Press %s in-game for Attachments >>>", keyName)
        }
        if (!isHidden(hideFlags, GunTooltipPart.PACK_INFO)) {
            appendPackInfo(gunId, tooltip)
        }
        appendIdLine(advanced, tooltip, gunId)
    }

    /**
     * 配件提示，结构与上游 ClientAttachmentItemTooltip 一致：
     * 内置标记 → 描述 → 后坐推力 → 消焰/消烟 → 激光颜色 → 倍率 → 测距/火控/热成像/弹量显示 → 扩容等级 → 属性修改 →
     * Shift 提示 / 支持的枪械 → 枪包名。
     */
    internal fun appendAttachmentTooltip(stack: ItemStack, iAttachment: IAttachment, tooltip: MutableList<String>): Unit {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val attachmentId = iAttachment.getAttachmentId(stack)
        if (VirtualOemAttachment.isBuiltinAttachment(attachmentId)) {
            // 文案自带 §9；上游没有样式的提示行默认是金色
            tooltip += "${TextFormatting.GOLD}${localizedLabel(BUILTIN_ATTACHMENT_TOOLTIP_KEY, "\u00a79Built-in attachment")}"
        }
        snapshot.attachments[attachmentId]?.let { attachment ->
            attachment.index.tooltip?.takeIf(String::isNotBlank)?.let(::localizeOrRaw)?.split("\n")?.forEach { line ->
                tooltip += "${TextFormatting.GRAY}$line"
            }
            // 上游 1.2.0：带后坐推力修改的配件显示一行青色提示
            if ((attachment.data.modifiers["recoil_push"]?.getValue() as? com.google.gson.JsonElement)?.isJsonObject == true) {
                tooltip += "${TextFormatting.AQUA}${localizedLabel("tooltip.tacz.attachment.recoil_push", "+ Recoil Propulsion")}"
            }
            appendHiderLine(attachment.data.raw, "flash_hider", tooltip)
            appendHiderLine(attachment.data.raw, "smoke_hider", tooltip)
            attachmentLaserColor(stack)?.let { rgb ->
                val text = localizedFormattedLabel("tooltip.tacz.attachment.laser.color", "Laser Color: %s", rgbToHex(rgb))
                tooltip += TooltipMarkers.mark(TooltipMarkers.COLORED_TEXT) + TooltipMarkers.nearestFormatting(rgb) + text
            }
            val type = AttachmentType.fromSerializedName(attachment.index.type)
            if (type == AttachmentType.SCOPE) {
                TACZGunPackPresentation.resolveAttachmentZoomLevels(snapshot, attachmentId)?.let { zoom ->
                    val zoomText = zoom.joinToString(", ") { value -> "x$value" }
                    tooltip += "${TextFormatting.GOLD}${localizedFormattedLabel("tooltip.tacz.attachment.zoom", "Zoom: %s", zoomText)}"
                }
            }
            TACZGunPackPresentation.resolveOpticFeatures(snapshot, attachmentId)?.let { appendOpticFeatures(it, type, tooltip) }
            if (type == AttachmentType.EXTENDED_MAG) {
                val color = when (attachment.data.extendedMagLevel) {
                    1 -> TextFormatting.GRAY
                    2 -> TextFormatting.BLUE
                    3 -> TextFormatting.LIGHT_PURPLE
                    else -> null
                }
                color?.let {
                    val key = "tooltip.tacz.attachment.extended_mag_level_${attachment.data.extendedMagLevel}"
                    tooltip += "$it${localizedLabel(key, key)}"
                }
            }
            val defaultDistance = LegacyConfigManager.common.defaultGunFireSoundDistance.coerceAtLeast(0)
            val modifierLines = modifierLineCache.get(snapshot, attachmentId to defaultDistance) {
                AttachmentModifierTooltip.lines(attachment.data.modifiers, defaultDistance)
            }
            modifierLines.forEach { line ->
                tooltip += "${line.color}${localizedLabel(line.key, line.key)}"
            }
        }
        if (shiftDown()) {
            val guns = supportGunIds(attachmentId)
            val header = localizedLabel("tooltip.tacz.attachment.yaw.support", "Support Guns:")
            tooltip += TooltipMarkers.mark(TooltipMarkers.SUPPORT_HEADER) + TextFormatting.WHITE + header
            // 图标网格：首行留出网格宽度，其余行留空，图标在 RenderTooltipEvent 里补画
            tooltip += TooltipMarkers.mark(TooltipMarkers.GUN_GRID) + padding(TooltipMarkers.gridWidth(guns.size))
            repeat(TooltipMarkers.gridRows(guns.size) * TooltipMarkers.GRID_TEXT_LINES_PER_ROW - 1) { tooltip += "" }
        } else {
            tooltip += "${TextFormatting.GRAY}${localizedLabel("tooltip.tacz.attachment.yaw.shift", "Press [Shift] to see the support guns")}"
        }
        appendPackInfo(attachmentId, tooltip)
    }

    /** 消焰/消烟倍率：小于 1 为减少（绿），大于 1 为增加（红） */
    private fun appendHiderLine(raw: JsonObject, key: String, tooltip: MutableList<String>) {
        val scale = raw.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asFloat
            ?.takeIf { it.isFinite() && it >= 0f } ?: return
        val (color, suffix) = when {
            scale < 1f -> TextFormatting.GREEN to "decrease"
            scale > 1f -> TextFormatting.RED to "increase"
            else -> return
        }
        tooltip += "$color${localizedLabel("tooltip.tacz.attachment.$key.$suffix", key)}"
    }

    private fun appendOpticFeatures(features: TACZGunPackPresentation.OpticFeatures, type: AttachmentType, tooltip: MutableList<String>) {
        fun line(key: String, fallback: String) {
            tooltip += "${TextFormatting.AQUA}${localizedLabel("tooltip.tacz.attachment.$key", fallback)}"
        }
        if (features.rangefinder) line("rangefinder", "+ Rangefinder")
        if (features.impactPrediction) line("fire_control", "+ Fire Control")
        if (type == AttachmentType.SCOPE) {
            features.thermalMode?.let { line("thermal_imaging.$it", "+ Thermal Imaging") }
            if (features.texts.any { localizeOrRaw(it)?.contains("%ammo_count%") == true }) line("ammo_counter", "+ Ammo Counter")
        }
    }

    /** 配件提示里显示的激光颜色：玩家自定义的颜色优先，其次是配件 display 里的默认颜色。 */
    internal fun attachmentLaserColor(stack: ItemStack): Int? {
        val iAttachment = stack.item as? IAttachment ?: return null
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val attachmentId = iAttachment.getAttachmentId(stack)
        if (!snapshot.attachments.containsKey(attachmentId)) {
            return null
        }
        if (iAttachment.hasCustomLaserColor(stack)) {
            return iAttachment.getLaserColor(stack) and 0xFFFFFF
        }
        return TACZGunPackPresentation.resolveAttachmentLaserConfig(snapshot, attachmentId)?.defaultColor?.and(0xFFFFFF)
    }

    /** 能装这个配件的枪；同一份运行时数据内缓存（上游缓存 5 秒）。 */
    internal fun supportGunIds(attachmentId: ResourceLocation): List<ResourceLocation> {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        return supportGunCache.get(snapshot, attachmentId) { TACZGunPackPresentation.compatibleGunIds(snapshot, attachmentId) }
    }

    internal fun rgbToHex(rgb: Int): String = String.format(Locale.ROOT, "#%02X%02X%02X", rgb shr 16 and 0xFF, rgb shr 8 and 0xFF, rgb and 0xFF)

    /** 用空格占出指定像素宽度。 */
    internal fun padding(pixels: Int): String {
        val spaceWidth = textWidth(" ").coerceAtLeast(1)
        return " ".repeat(((pixels + spaceWidth - 1) / spaceWidth).coerceAtLeast(0))
    }

    private fun appendWrappedDescription(tooltip: MutableList<String>, tooltipKeyOrText: String?): Unit {
        val description = tooltipKeyOrText?.takeIf { it.isNotBlank() }?.let(::localizeOrRaw)?.trim().orEmpty()
        if (description.isBlank()) {
            return
        }
        description.lines()
            .flatMap { line -> wrapText(line, GUN_DESCRIPTION_WRAP_WIDTH) }
            .take(GUN_DESCRIPTION_MAX_LINES)
            .forEach { line -> tooltip += "${TextFormatting.GRAY}$line" }
    }

    private fun appendGunAmmoInfo(
        stack: ItemStack,
        iGun: IGun,
        gunData: GunCombatData,
        displayRaw: JsonObject?,
        tooltip: MutableList<String>,
    ): Unit {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val ammoName = gunData.ammoId
            ?.let(snapshot.ammos::get)
            ?.let(TACZAmmoIndexDefinition::name)
            ?.let(::localizeOrRaw)
            ?.takeIf { it.isNotBlank() }
            ?: localizedLabel("config.tacz.common.ammo", "Ammo")
        // 上游：弹药名与数量右移 20 像素，左侧画弹药图标
        val indent = padding(AMMO_ICON_INDENT)
        tooltip += TooltipMarkers.mark(TooltipMarkers.AMMO_ICON) + TextFormatting.GOLD + indent + ammoName

        if (iGun.useInventoryAmmo(stack)) {
            tooltip += "${TextFormatting.YELLOW}$indent${localizedLabel("tooltip.tacz.gun.inventory_mode", "Use Inv. Ammo")}"
            return
        }
        val currentAmmo = getCurrentAmmoWithBarrel(stack, iGun, gunData)
        val maxAmmo = getMaxAmmoWithBarrel(stack, gunData)
        val percentStyle = displayRaw?.stringValue("ammo_count_style").equals("percent", ignoreCase = true)
        val countText = if (percentStyle) {
            AMMO_PERCENT_FORMAT.format(currentAmmo.toDouble() / (if (maxAmmo == 0) 1 else maxAmmo))
        } else {
            "$currentAmmo/$maxAmmo"
        }
        val text = if (iGun.useDummyAmmo(stack)) "$countText (${iGun.getDummyAmmoAmount(stack)})" else countText
        tooltip += "${TextFormatting.DARK_GRAY}$indent$text"
    }

    private fun appendGunBaseInfo(
        gunIndex: TACZGunIndexDefinition,
        stats: TACZGunPropertyResolver.TooltipStats,
        displayRaw: JsonObject?,
        tooltip: MutableList<String>,
    ): Unit {
        // 上游的等级系统未实现（等级与上限都为 0），提示固定显示 0 (MAX)
        tooltip += "${TextFormatting.DARK_GRAY}${localizedLabel("tooltip.tacz.gun.level", "Level: ")}${TextFormatting.DARK_PURPLE}0 (MAX)"
        if (gunIndex.type.isNotBlank()) {
            // 枪包语言文件提供 tacz.type.<type>.name；与上游一样，没有翻译时显示键名
            val typeKey = "tacz.type.${gunIndex.type}.name"
            val typeName = localizedLabel(typeKey, typeKey)
            tooltip += "${TextFormatting.DARK_GRAY}${localizedLabel("tooltip.tacz.gun.type", "Type: ")}${TextFormatting.AQUA}$typeName"
        }
        val perProjectile = (displayRaw?.stringValue("damage_style") ?: "per_projectile").equals("per_projectile", ignoreCase = true)
        val damageText = StringBuilder(DAMAGE_FORMAT.format(stats.damage))
        if (perProjectile && stats.bulletAmount > 1) {
            damageText.append(" (").append(DAMAGE_FORMAT.format(stats.damage / stats.bulletAmount)).append("x").append(stats.bulletAmount).append(")")
        }
        stats.explosionDamage?.let { explosion ->
            damageText.append(" + ").append(DAMAGE_FORMAT.format(explosion)).append(localizedLabel("tooltip.tacz.gun.explosion", " (Explosion)"))
        }
        tooltip += "${TextFormatting.DARK_GRAY}${localizedLabel("tooltip.tacz.gun.damage", "Damage: ")}${TextFormatting.AQUA}$damageText"
    }

    private fun appendExtraDamageInfo(stats: TACZGunPropertyResolver.TooltipStats, tooltip: MutableList<String>): Unit {
        tooltip += "${TextFormatting.GOLD}" +
            localizedFormattedLabel("tooltip.tacz.gun.armor_ignore", "%s Minecraft Armor Piercing", PERCENT_FORMAT.format(stats.armorIgnore))
        tooltip += "${TextFormatting.GOLD}" +
            localizedFormattedLabel("tooltip.tacz.gun.head_shot_multiplier", "%s Headshot Damage", PERCENT_FORMAT.format(stats.headShotMultiplier))
        val movementPenalty = -LegacyConfigManager.server.weightSpeedMultiplier * stats.weight
        tooltip += "${TextFormatting.RED}" +
            localizedFormattedLabel("tooltip.tacz.gun.movement_speed", "Movement speed: %s", PERCENT_D1_FORMAT.format(movementPenalty))
    }

    private fun appendPackInfo(gunId: ResourceLocation, tooltip: MutableList<String>): Unit {
        // 上游只显示枪包名（蓝色斜体），没有 "Pack:" 前缀
        val packName = TACZGunPackRuntimeRegistry.getSnapshot().packInfos[gunId.namespace]?.name?.let(::localizeOrRaw)
            ?.takeIf { it.isNotBlank() }
            ?: return
        tooltip += "${TextFormatting.BLUE}${TextFormatting.ITALIC}$packName"
    }

    private fun appendIndexedTooltip(entry: IndexedTooltipEntry?, tooltip: MutableList<String>): Unit {
        appendDescription(tooltip, entry?.tooltip)
    }

    /**
     * 弹药盒提示，与上游 AmmoBoxItem.appendHoverText + ClientAmmoBoxTooltip 一致：
     * 装有弹药时先显示弹药图标、弹药名（金色）与数量（创造弹药盒显示 ∞），再显示用法。
     */
    private fun appendAmmoBoxTooltip(stack: ItemStack, ammoBox: IAmmoBox, tooltip: MutableList<String>): Unit {
        val ammoId = ammoBox.getAmmoId(stack)
        if (ammoId != DefaultAssets.EMPTY_AMMO_ID && ammoBox.getAmmoCount(stack) > 0) {
            val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
            val indent = padding(AMMO_ICON_INDENT)
            val ammoName = snapshot.ammos[ammoId]?.name?.let(::localizeOrRaw)?.takeIf(String::isNotBlank)
                ?: TACZGunPackPresentation.localizedAmmoName(snapshot, ammoId)
            val count = if (ammoBox.isCreative(stack)) {
                "\u221e"
            } else {
                localizedFormattedLabel("tooltip.tacz.ammo_box.count", "Count: %d", ammoBox.getAmmoCount(stack))
            }
            tooltip += TooltipMarkers.mark(TooltipMarkers.AMMO_ICON) + TextFormatting.GOLD + indent + ammoName
            tooltip += "${TextFormatting.DARK_GRAY}$indent$count"
        }
        when {
            ammoBox.isAllTypeCreative(stack) -> {
                tooltip += "${TextFormatting.GOLD}${localizedLabel("tooltip.tacz.ammo_box.usage.all_type_creative", "It is directly possible to supply unlimited ammo for all types")}"
            }
            ammoBox.isCreative(stack) -> {
                tooltip += "${TextFormatting.YELLOW}${localizedLabel("tooltip.tacz.ammo_box.usage.creative.1", "Pick up the box in the inventory and right-click on the ammo")}"
                tooltip += "${TextFormatting.YELLOW}${localizedLabel("tooltip.tacz.ammo_box.usage.creative.2", "Then an unlimited amount of ammo of that type can then be supplied")}"
            }
            else -> {
                tooltip += "${TextFormatting.GRAY}${localizedLabel("tooltip.tacz.ammo_box.usage.deposit", "- Deposit Ammo: Pick up the box in the inventory and right-click on the ammo")}"
                tooltip += "${TextFormatting.GRAY}${localizedLabel("tooltip.tacz.ammo_box.usage.remove", "- Remove Ammo: Pick up the box in the inventory and right-click on the empty slot")}"
            }
        }
    }

    private fun appendDescription(tooltip: MutableList<String>, tooltipKeyOrText: String?): Unit {
        val description = tooltipKeyOrText?.takeIf { it.isNotBlank() }?.let(::localizeOrRaw)?.trim().orEmpty()
        if (description.isBlank()) {
            return
        }
        description.lines()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .forEach { line -> tooltip += "${TextFormatting.GRAY}$line" }
    }

    private fun appendIdLine(advanced: Boolean, tooltip: MutableList<String>, id: ResourceLocation?): Unit {
        if (!advanced || !LegacyConfigManager.client.enableTaczIdInTooltip || id == null) {
            return
        }
        val idText = if (I18n.canTranslate("gui.tacz.gun_smith_table.error.id")) {
            I18n.translateToLocalFormatted("gui.tacz.gun_smith_table.error.id", id)
        } else {
            "ID: $id"
        }
        tooltip += "${TextFormatting.DARK_GRAY}$idText"
    }

    private fun resolveIndexedEntry(stack: ItemStack): IndexedTooltipEntry? {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        resolveAmmoId(stack)?.let { ammoId ->
            val ammo = snapshot.ammos[ammoId] ?: return@let
            return IndexedTooltipEntry(id = ammoId, name = ammo.name, tooltip = ammo.tooltip)
        }
        resolveAttachmentId(stack)?.let { attachmentId ->
            val attachment = snapshot.attachments[attachmentId] ?: return@let
            return IndexedTooltipEntry(id = attachmentId, name = attachment.index.name, tooltip = attachment.index.tooltip)
        }
        resolveBlockId(stack)?.let { blockId ->
            val block = snapshot.blocks[blockId] ?: return@let
            return IndexedTooltipEntry(id = blockId, name = block.index.name, tooltip = block.index.tooltip)
        }
        return null
    }

    private fun resolveAmmoId(stack: ItemStack): ResourceLocation? {
        val item = stack.item
        if (item is IAmmo) {
            return item.getAmmoId(stack).takeUnless { it.path == "empty" }
        }
        if (item is IAmmoBox) {
            return item.getAmmoId(stack).takeUnless { it.path == "empty" }
        }
        return stack.tagCompound?.getString(AmmoItem.AMMO_ID_TAG)?.takeIf { it.isNotBlank() }?.let(::safeResourceLocation)
    }

    private fun resolveAttachmentId(stack: ItemStack): ResourceLocation? {
        return stack.tagCompound?.getString(ATTACHMENT_ID_TAG)?.takeIf { it.isNotBlank() }?.let(::safeResourceLocation)
    }

    private fun resolveBlockId(stack: ItemStack): ResourceLocation? {
        return stack.tagCompound?.getString(BLOCK_ID_TAG)?.takeIf { it.isNotBlank() }?.let(::safeResourceLocation)
    }

    private fun resolveGenericId(stack: ItemStack): ResourceLocation? {
        return resolveAmmoId(stack) ?: resolveAttachmentId(stack) ?: resolveBlockId(stack)
    }

    private fun isHidden(mask: Int, part: GunTooltipPart): Boolean {
        return mask and part.mask != 0
    }

    private fun localizeOrRaw(keyOrText: String): String {
        if (keyOrText.isBlank()) {
            return ""
        }
        TACZGunPackPresentation.localizedText(TACZGunPackRuntimeRegistry.getSnapshot(), keyOrText)?.let { return it }
        return if (I18n.canTranslate(keyOrText)) I18n.translateToLocal(keyOrText) else keyOrText
    }

    private fun localizedLabel(key: String, fallback: String): String {
        return TACZGunPackPresentation.localizedText(TACZGunPackRuntimeRegistry.getSnapshot(), key)
            ?: if (I18n.canTranslate(key)) I18n.translateToLocal(key) else fallback
    }

    private fun localizedFormattedLabel(key: String, fallback: String, vararg args: Any): String {
        val template = TACZGunPackPresentation.localizedText(TACZGunPackRuntimeRegistry.getSnapshot(), key)
            ?: if (I18n.canTranslate(key)) I18n.translateToLocal(key) else fallback
        return runCatching { String.format(Locale.ROOT, template, *args) }.getOrElse { template }
    }

    private fun safeResourceLocation(path: String): ResourceLocation? {
        return runCatching { ResourceLocation(path) }.getOrNull()
    }

    private fun ensureTag(stack: ItemStack): NBTTagCompound {
        val existing = stack.tagCompound
        if (existing != null) {
            return existing
        }
        val created = NBTTagCompound()
        stack.tagCompound = created
        return created
    }

    private fun JsonObject.intValue(memberName: String): Int =
        get(memberName)?.takeIf { it.isJsonPrimitive }?.asInt ?: 0

    private fun JsonObject.floatValue(memberName: String): Float =
        get(memberName)?.takeIf { it.isJsonPrimitive }?.asFloat ?: 0f

    private fun JsonObject.stringValue(memberName: String): String? =
        get(memberName)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonObject.booleanValue(memberName: String): Boolean =
        get(memberName)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
}
