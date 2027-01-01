package com.tacz.legacy.common.item

import com.google.gson.JsonObject
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.addon.ammobox.AmmoBoxBaubles
import com.tacz.legacy.addon.durability.GunDurability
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
import net.minecraftforge.common.util.Constants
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

    /** 客户端注入：按像素宽度折行（服务端与单元测试只按换行符拆分）。 */
    @Volatile
    internal var wrapText: (String, Int) -> List<String> = { text, _ -> text.lines() }

    /** 客户端注入：改装键当前绑定的按键名。 */
    @Volatile
    internal var refitKeyName: () -> String = { "Z" }

    /** 客户端注入：Shift 是否按下（上游 Screen.hasShiftDown）。 */
    @Volatile
    internal var shiftDown: () -> Boolean = { false }

    private const val MAX_DISPLAY_AMMO: Int = 9999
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
            is IAmmoBox -> appendAmmoBoxTooltip(stack, item, tooltip)
        }
    }

    internal fun getCurrentAmmoWithBarrel(stack: ItemStack, iGun: IGun, gunData: GunCombatData): Int {
        val barrelAmmo = if (iGun.hasBulletInBarrel(stack) && gunData.boltType != BoltType.OPEN_BOLT) 1 else 0
        return iGun.getCurrentAmmoCount(stack) + barrelAmmo
    }

    /** 上游提示里的上限：膛内有弹时当前数与上限都加 1 */
    internal fun getMaxAmmoWithBarrel(stack: ItemStack, iGun: IGun, gunData: GunCombatData): Int {
        val barrelAmmo = if (iGun.hasBulletInBarrel(stack) && gunData.boltType != BoltType.OPEN_BOLT) 1 else 0
        return LegacyGunRefitRuntime.computeAmmoCapacity(stack) + barrelAmmo
    }

    /** 上游 ClientAmmoCount.get：不需要检查弹药时（创造模式）固定为 9999 */
    internal fun countInventoryAmmo(player: EntityPlayer, gunStack: ItemStack): Int {
        val iGun = gunStack.item as? IGun ?: return 0
        if (!IGunOperator.fromLivingEntity(player).needCheckAmmo()) {
            return MAX_DISPLAY_AMMO
        }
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
            total += countBoxAmmo(inventoryStack, gunStack)
        }
        AmmoBoxBaubles.wornBoxes(player).forEach { total += countBoxAmmo(it, gunStack) }
        return total.coerceAtMost(MAX_DISPLAY_AMMO)
    }

    /** 创造模式弹药盒按 [MAX_DISPLAY_AMMO] 计算 */
    private fun countBoxAmmo(stack: ItemStack, gunStack: ItemStack): Int {
        val box = stack.item as? IAmmoBox ?: return 0
        return when {
            !box.isAmmoBoxOfGun(gunStack, stack) -> 0
            box.isAllTypeCreative(stack) || box.isCreative(stack) -> MAX_DISPLAY_AMMO
            else -> box.getAmmoCount(stack).coerceAtMost(MAX_DISPLAY_AMMO)
        }
    }

    internal fun resolveHeatInfo(stack: ItemStack, gunId: ResourceLocation, iGun: IGun): HeatInfo? {
        val raw = TACZGunPackRuntimeRegistry.getSnapshot().guns[gunId]?.data?.raw ?: return null
        val heat = raw.get("heat")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val max = heat.floatValue("max")
        if (max <= 0f) {
            return null
        }
        // 上游 hasHeatData：枪上还没有热量数据（从没开过火）时不显示热量条
        val current = stack.tagCompound?.takeIf { it.hasKey(GUN_HEAT_AMOUNT_TAG, Constants.NBT.TAG_FLOAT) }
            ?.getFloat(GUN_HEAT_AMOUNT_TAG)?.coerceAtLeast(0f) ?: return null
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
            appendIdLine(advanced, tooltip, IGun.GUN_ID_TAG, gunId)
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
        appendJamChance(stack, tooltip)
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
            val tips = localizedFormattedLabel("tooltip.tacz.gun.tips", "<<< Press %s in-game for Attachments >>>", keyName)
            tooltip += TooltipMarkers.line(TooltipLineKind.FORMATTED, "${TextFormatting.YELLOW}${TextFormatting.ITALIC}$tips", gap = 4)
        }
        if (!isHidden(hideFlags, GunTooltipPart.PACK_INFO)) {
            tooltip += TooltipMarkers.line(TooltipLineKind.FORMATTED, packInfoText(gunId), gap = 4)
        }
        appendIdLine(advanced, tooltip, IGun.GUN_ID_TAG, gunId)
    }

    /** 附加内容“耐久”：现在的卡弹几率 */
    private fun appendJamChance(stack: ItemStack, tooltip: MutableList<String>) {
        val profile = GunDurability.profile(stack)?.takeIf { it.jam } ?: return
        val chance = String.format(Locale.ROOT, "%.2f%%", profile.jamChance(GunDurability.remaining(stack.tagCompound, profile)) * 100f)
        val text = localizedFormattedLabel("tooltip.tacz.addon.durability.jam_chance", "Jam Chance: %s", "${TextFormatting.AQUA}$chance")
        tooltip += TooltipMarkers.line(TooltipLineKind.GUN_STAT, text, gap = 4)
    }

    /**
     * 配件提示，结构与上游 ClientAttachmentItemTooltip 一致：
     * 内置标记 → 描述 → 后坐推力 → 消焰/消烟 → 激光颜色 → 倍率 → 测距/火控/热成像/弹量显示 → 扩容等级 → 属性修改 →
     * Shift 提示 / 支持的枪械 → 枪包名。
     */
    internal fun appendAttachmentTooltip(stack: ItemStack, iAttachment: IAttachment, tooltip: MutableList<String>): Unit {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val attachmentId = iAttachment.getAttachmentId(stack)
        // 上游没有样式的提示行默认是金色
        fun component(text: String) {
            tooltip += TooltipMarkers.line(TooltipLineKind.GOLD, text)
        }
        if (VirtualOemAttachment.isBuiltinAttachment(attachmentId)) {
            // 文案自带 §9
            component(localizedLabel(BUILTIN_ATTACHMENT_TOOLTIP_KEY, "\u00a79Built-in attachment"))
        }
        snapshot.attachments[attachmentId]?.let { attachment ->
            attachment.index.tooltip?.takeIf(String::isNotBlank)?.let(::localizeOrRaw)?.split("\n")?.forEach { line ->
                component("${TextFormatting.GRAY}$line")
            }
            // 上游 1.2.0：带后坐推力修改的配件显示一行青色提示
            if ((attachment.data.modifiers["recoil_push"]?.getValue() as? com.google.gson.JsonElement)?.isJsonObject == true) {
                component("${TextFormatting.AQUA}${localizedLabel("tooltip.tacz.attachment.recoil_push", "+ Recoil Propulsion")}")
            }
            hiderLine(attachment.data.raw, "flash_hider")?.let(::component)
            hiderLine(attachment.data.raw, "smoke_hider")?.let(::component)
            attachmentLaserColor(stack)?.let { rgb ->
                val text = localizedFormattedLabel("tooltip.tacz.attachment.laser.color", "Laser Color: %s", rgbToHex(rgb))
                tooltip += TooltipMarkers.line(TooltipLineKind.LASER_COLOR, "${TooltipMarkers.nearestFormatting(rgb)}$text")
            }
            val type = AttachmentType.fromSerializedName(attachment.index.type)
            if (type == AttachmentType.SCOPE) {
                TACZGunPackPresentation.resolveAttachmentZoomLevels(snapshot, attachmentId)?.let { zoom ->
                    val zoomText = zoom.joinToString(", ") { value -> "x$value" }
                    component("${TextFormatting.GOLD}${localizedFormattedLabel("tooltip.tacz.attachment.zoom", "Zoom: %s", zoomText)}")
                }
            }
            TACZGunPackPresentation.resolveOpticFeatures(snapshot, attachmentId)?.let { opticFeatureLines(it, type).forEach(::component) }
            if (type == AttachmentType.EXTENDED_MAG) {
                val color = when (attachment.data.extendedMagLevel) {
                    1 -> TextFormatting.GRAY
                    2 -> TextFormatting.BLUE
                    3 -> TextFormatting.LIGHT_PURPLE
                    else -> null
                }
                color?.let {
                    val key = "tooltip.tacz.attachment.extended_mag_level_${attachment.data.extendedMagLevel}"
                    component("$it${localizedLabel(key, key)}")
                }
            }
            val defaultDistance = LegacyConfigManager.common.defaultGunFireSoundDistance.coerceAtLeast(0)
            val modifierLines = modifierLineCache.get(snapshot, attachmentId to defaultDistance) {
                AttachmentModifierTooltip.lines(attachment.data.modifiers, defaultDistance)
            }
            modifierLines.forEach { line -> component("${line.color}${localizedLabel(line.key, line.key)}") }
        }
        if (shiftDown()) {
            val header = localizedLabel("tooltip.tacz.attachment.yaw.support", "Support Guns:")
            tooltip += TooltipMarkers.line(TooltipLineKind.SUPPORT_HEADER, header, gap = 5)
            // 图标网格由 TooltipRenderer 按 supportGunIds 绘制
            tooltip += TooltipMarkers.line(TooltipLineKind.GUN_GRID, "", gap = 3)
            tooltip += TooltipMarkers.line(TooltipLineKind.PACK_NAME, packInfoText(attachmentId))
        } else {
            val hint = localizedLabel("tooltip.tacz.attachment.yaw.shift", "Press [Shift] to see the support guns")
            tooltip += TooltipMarkers.line(TooltipLineKind.SHIFT_HINT, hint, gap = 5)
            tooltip += TooltipMarkers.line(TooltipLineKind.PACK_NAME, packInfoText(attachmentId), gap = 3)
        }
    }

    /** 消焰/消烟倍率：小于 1 为减少（绿），大于 1 为增加（红） */
    private fun hiderLine(raw: JsonObject, key: String): String? {
        val scale = raw.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asFloat
            ?.takeIf { it.isFinite() && it >= 0f } ?: return null
        val (color, suffix) = when {
            scale < 1f -> TextFormatting.GREEN to "decrease"
            scale > 1f -> TextFormatting.RED to "increase"
            else -> return null
        }
        return "$color${localizedLabel("tooltip.tacz.attachment.$key.$suffix", key)}"
    }

    private fun opticFeatureLines(features: TACZGunPackPresentation.OpticFeatures, type: AttachmentType): List<String> = buildList {
        fun line(key: String, fallback: String) {
            add("${TextFormatting.AQUA}${localizedLabel("tooltip.tacz.attachment.$key", fallback)}")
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

    private fun appendWrappedDescription(tooltip: MutableList<String>, tooltipKeyOrText: String?): Unit {
        val description = tooltipKeyOrText?.takeIf { it.isNotBlank() }?.let(::localizeOrRaw)?.trim().orEmpty()
        if (description.isBlank()) {
            return
        }
        description.lines()
            .flatMap { line -> wrapText(line, GUN_DESCRIPTION_WRAP_WIDTH) }
            .take(GUN_DESCRIPTION_MAX_LINES)
            .forEachIndexed { index, line -> tooltip += TooltipMarkers.line(TooltipLineKind.DESCRIPTION, line, gap = if (index == 0) 2 else 0) }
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
        tooltip += TooltipMarkers.line(TooltipLineKind.GUN_AMMO_NAME, ammoName, gap = 4)

        if (iGun.useInventoryAmmo(stack)) {
            val text = localizedLabel("tooltip.tacz.gun.inventory_mode", "Use Inv. Ammo")
            tooltip += TooltipMarkers.line(TooltipLineKind.GUN_AMMO_COUNT, "${TextFormatting.YELLOW}$text")
            return
        }
        val currentAmmo = getCurrentAmmoWithBarrel(stack, iGun, gunData)
        val maxAmmo = getMaxAmmoWithBarrel(stack, iGun, gunData)
        val percentStyle = displayRaw?.stringValue("ammo_count_style").equals("percent", ignoreCase = true)
        val countText = if (percentStyle) {
            AMMO_PERCENT_FORMAT.format(currentAmmo.toDouble() / (if (maxAmmo == 0) 1 else maxAmmo))
        } else {
            "$currentAmmo/$maxAmmo"
        }
        val text = if (iGun.useDummyAmmo(stack)) "$countText (${iGun.getDummyAmmoAmount(stack)})" else countText
        tooltip += TooltipMarkers.line(TooltipLineKind.GUN_AMMO_COUNT, text)
    }

    private fun appendGunBaseInfo(
        gunIndex: TACZGunIndexDefinition,
        stats: TACZGunPropertyResolver.TooltipStats,
        displayRaw: JsonObject?,
        tooltip: MutableList<String>,
    ): Unit {
        // 上游的等级系统未实现（等级与上限都为 0），提示固定显示 0 (MAX)
        val level = "${localizedLabel("tooltip.tacz.gun.level", "Level: ")}${TextFormatting.DARK_PURPLE}0 (MAX)"
        tooltip += TooltipMarkers.line(TooltipLineKind.GUN_STAT, level, gap = 4)
        if (gunIndex.type.isNotBlank()) {
            // 枪包语言文件提供 tacz.type.<type>.name；与上游一样，没有翻译时显示键名
            val typeKey = "tacz.type.${gunIndex.type}.name"
            val typeName = localizedLabel(typeKey, typeKey)
            tooltip += TooltipMarkers.line(TooltipLineKind.GUN_STAT, "${localizedLabel("tooltip.tacz.gun.type", "Type: ")}${TextFormatting.AQUA}$typeName")
        }
        val perProjectile = (displayRaw?.stringValue("damage_style") ?: "per_projectile").equals("per_projectile", ignoreCase = true)
        val damageText = StringBuilder(DAMAGE_FORMAT.format(stats.damage))
        if (perProjectile && stats.bulletAmount > 1) {
            damageText.append(" (").append(DAMAGE_FORMAT.format(stats.damage / stats.bulletAmount)).append("x").append(stats.bulletAmount).append(")")
        }
        stats.explosionDamage?.let { explosion ->
            damageText.append(" + ").append(DAMAGE_FORMAT.format(explosion)).append(localizedLabel("tooltip.tacz.gun.explosion", " (Explosion)"))
        }
        tooltip += TooltipMarkers.line(TooltipLineKind.GUN_STAT, "${localizedLabel("tooltip.tacz.gun.damage", "Damage: ")}${TextFormatting.AQUA}$damageText")
    }

    private fun appendExtraDamageInfo(stats: TACZGunPropertyResolver.TooltipStats, tooltip: MutableList<String>): Unit {
        val armorIgnore = localizedFormattedLabel("tooltip.tacz.gun.armor_ignore", "%s Minecraft Armor Piercing", PERCENT_FORMAT.format(stats.armorIgnore))
        tooltip += TooltipMarkers.line(TooltipLineKind.GOLD, armorIgnore, gap = 4)
        val headShot = localizedFormattedLabel("tooltip.tacz.gun.head_shot_multiplier", "%s Headshot Damage", PERCENT_FORMAT.format(stats.headShotMultiplier))
        tooltip += TooltipMarkers.line(TooltipLineKind.GOLD, headShot)
        val movementPenalty = -LegacyConfigManager.server.weightSpeedMultiplier * stats.weight
        val movement = localizedFormattedLabel("tooltip.tacz.gun.movement_speed", "Movement speed: %s", PERCENT_D1_FORMAT.format(movementPenalty))
        tooltip += TooltipMarkers.line(TooltipLineKind.FORMATTED, "${TextFormatting.RED}$movement")
    }

    /** 上游只显示枪包名（蓝色斜体），没有 "Pack:" 前缀；没有枪包信息时仍保留这一行的高度 */
    private fun packInfoText(contentId: ResourceLocation): String {
        val packName = TACZGunPackRuntimeRegistry.getSnapshot().packInfos[contentId.namespace]?.name?.let(::localizeOrRaw)
            ?.takeIf { it.isNotBlank() }
            ?: return ""
        return "${TextFormatting.BLUE}${TextFormatting.ITALIC}$packName"
    }

    /** 工作台等方块的提示（上游 ClientBlockItemTooltip）：描述 → 空 6 像素 → 枪包名 */
    internal fun appendBlockTooltip(blockId: ResourceLocation, tooltip: MutableList<String>) {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        snapshot.blocks[blockId]?.index?.tooltip?.takeIf(String::isNotBlank)?.let(::localizeOrRaw)?.split("\n")?.forEach { line ->
            tooltip += TooltipMarkers.line(TooltipLineKind.DESCRIPTION, line)
        }
        packInfoText(blockId).takeIf(String::isNotEmpty)?.let { tooltip += TooltipMarkers.line(TooltipLineKind.PACK_NAME, it, gap = 6) }
    }

    /** 上游 ClientAmmoStorageTooltip：每种弹药一格图标、名字与数量，超出的种类只显示个数 */
    internal fun appendAmmoStorageContents(entries: List<Pair<ItemStack, Long>>, hidden: Int, tooltip: MutableList<String>) {
        entries.forEach { (ammo, count) ->
            tooltip += TooltipMarkers.line(TooltipLineKind.BOX_AMMO_NAME, ammo.displayName, gap = 4)
            tooltip += TooltipMarkers.line(TooltipLineKind.BOX_AMMO_COUNT, ammoCountText(count), gap = 1)
        }
        if (hidden > 0) {
            val text = localizedFormattedLabel("container.shulkerBox.more", "and %s more...", hidden)
            tooltip += TooltipMarkers.line(TooltipLineKind.BOX_HIDDEN_COUNT, "${TextFormatting.ITALIC}$text")
        }
    }

    private fun ammoCountText(count: Long): String = localizedFormattedLabel("tooltip.tacz.ammo_box.count", "Count: %d", count)

    /**
     * 弹药盒提示，与上游 AmmoBoxItem.appendHoverText + ClientAmmoBoxTooltip 一致：
     * 装有弹药时先显示弹药图标、弹药名（金色）与数量（创造弹药盒显示 ∞），再显示用法。
     */
    private fun appendAmmoBoxTooltip(stack: ItemStack, ammoBox: IAmmoBox, tooltip: MutableList<String>): Unit {
        val ammoId = ammoBox.getAmmoId(stack)
        if (ammoId != DefaultAssets.EMPTY_AMMO_ID && ammoBox.getAmmoCount(stack) > 0) {
            val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
            val ammoName = snapshot.ammos[ammoId]?.name?.let(::localizeOrRaw)?.takeIf(String::isNotBlank)
                ?: TACZGunPackPresentation.localizedAmmoName(snapshot, ammoId)
            val count = if (ammoBox.isCreative(stack)) "\u221e" else ammoCountText(ammoBox.getAmmoCount(stack).toLong())
            tooltip += TooltipMarkers.line(TooltipLineKind.BOX_AMMO_NAME, ammoName, gap = 4)
            tooltip += TooltipMarkers.line(TooltipLineKind.BOX_AMMO_COUNT, count, gap = 1)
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


    /** 上游 TooltipEvent.formatTooltip：高级提示里显示 NBT 键与 ID */
    internal fun appendIdLine(advanced: Boolean, tooltip: MutableList<String>, key: String, id: ResourceLocation): Unit {
        if (!advanced || !LegacyConfigManager.client.enableTaczIdInTooltip) {
            return
        }
        tooltip += "${TextFormatting.DARK_GRAY}$key: \"$id\""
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
