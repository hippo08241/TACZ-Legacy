package com.tacz.legacy.common.resource

import com.google.gson.JsonObject
import com.tacz.legacy.api.item.attachment.AttachmentType
import net.minecraft.util.ResourceLocation
import java.util.LinkedHashSet
import java.util.Locale

internal data class TACZAttachmentLaserConfigDefinition(
    val defaultColor: Int,
    val canEdit: Boolean,
    val length: Int,
    val width: Float,
    val thirdPersonLength: Float,
    val thirdPersonWidth: Float,
)

internal object TACZGunPackPresentation {
    @Volatile
    private var currentLanguageCodeResolverOverride: (() -> String?)? = null

    fun localeCandidates(): List<String> = localeCandidates(resolveCurrentClientLanguageCode(), Locale.getDefault())

    internal fun localeCandidates(currentLanguageCode: String?, fallbackLocale: Locale): List<String> {
        val candidates = LinkedHashSet<String>()
        if (currentLanguageCode.isNullOrBlank()) {
            addLocaleCandidates(candidates, fallbackLocale.toLanguageTag())
            addLocaleCandidates(candidates, fallbackLocale.toString())
        } else {
            addLocaleCandidates(candidates, currentLanguageCode)
        }
        candidates += DEFAULT_LOCALE
        return candidates.filter(String::isNotBlank).toList()
    }

    internal fun setCurrentLanguageCodeResolverForTests(resolver: (() -> String?)?) {
        currentLanguageCodeResolverOverride = resolver
    }

    fun localizedText(
        snapshot: TACZRuntimeSnapshot,
        key: String?,
        localeCandidates: Iterable<String> = localeCandidates(),
    ): String? {
        if (key.isNullOrBlank()) {
            return null
        }
        localeCandidates
            .map(::normalizeLocale)
            .forEach { locale ->
                snapshot.translations[locale]?.get(key)?.let { return it }
            }
        snapshot.translations["en_us"]?.get(key)?.let { return it }
        snapshot.translations.values.asSequence().mapNotNull { it[key] }.firstOrNull()?.let { return it }
        return null
    }

    fun localizedGunName(
        snapshot: TACZRuntimeSnapshot,
        gunId: ResourceLocation,
        fallback: String = prettyResourceName(gunId),
        localeCandidates: Iterable<String> = localeCandidates(),
    ): String = indexedName(snapshot, snapshot.guns[gunId]?.index?.name, fallback, localeCandidates)

    fun localizedGunTooltip(
        snapshot: TACZRuntimeSnapshot,
        gunId: ResourceLocation,
        localeCandidates: Iterable<String> = localeCandidates(),
    ): String? = localizedText(snapshot, snapshot.guns[gunId]?.index?.tooltip, localeCandidates)

    fun localizedAmmoName(
        snapshot: TACZRuntimeSnapshot,
        ammoId: ResourceLocation,
        fallback: String = prettyResourceName(ammoId),
        localeCandidates: Iterable<String> = localeCandidates(),
    ): String = indexedName(snapshot, snapshot.ammos[ammoId]?.name, fallback, localeCandidates)

    fun localizedAmmoTooltip(
        snapshot: TACZRuntimeSnapshot,
        ammoId: ResourceLocation,
        localeCandidates: Iterable<String> = localeCandidates(),
    ): String? = localizedText(snapshot, snapshot.ammos[ammoId]?.tooltip, localeCandidates)

    fun localizedAttachmentName(
        snapshot: TACZRuntimeSnapshot,
        attachmentId: ResourceLocation,
        fallback: String = prettyResourceName(attachmentId),
        localeCandidates: Iterable<String> = localeCandidates(),
    ): String = indexedName(snapshot, snapshot.attachments[attachmentId]?.index?.name, fallback, localeCandidates)

    fun localizedAttachmentTooltip(
        snapshot: TACZRuntimeSnapshot,
        attachmentId: ResourceLocation,
        localeCandidates: Iterable<String> = localeCandidates(),
    ): String? = localizedText(snapshot, snapshot.attachments[attachmentId]?.index?.tooltip, localeCandidates)

    fun localizedAttachmentTypeName(
        snapshot: TACZRuntimeSnapshot,
        attachmentId: ResourceLocation,
        localeCandidates: Iterable<String> = localeCandidates(),
    ): String? {
        val type = snapshot.attachments[attachmentId]?.index?.type?.takeIf(String::isNotBlank) ?: return null
        return localizedText(snapshot, "tacz.type.${type}.name", localeCandidates) ?: type
    }

    fun localizedBlockName(
        snapshot: TACZRuntimeSnapshot,
        blockId: ResourceLocation,
        fallback: String = prettyResourceName(blockId),
        localeCandidates: Iterable<String> = localeCandidates(),
    ): String = indexedName(snapshot, snapshot.blocks[blockId]?.index?.name, fallback, localeCandidates)

    /**
     * 物品名：枪包语言 → 模组语言 → 原文。与上游 Component.translatable(index.getName()) 一致，
     * 找不到翻译时显示键名本身；只有索引不存在时才退回到物品默认名。
     */
    private fun indexedName(
        snapshot: TACZRuntimeSnapshot,
        rawName: String?,
        fallback: String,
        localeCandidates: Iterable<String>,
    ): String = translatedOrRaw(snapshot, rawName, localeCandidates) ?: fallback

    /** 上游 Component.translatable(key)：枪包语言 → 模组语言 → 键名本身；键为空时返回 null。 */
    @Suppress("DEPRECATION")
    fun translatedOrRaw(
        snapshot: TACZRuntimeSnapshot,
        key: String?,
        localeCandidates: Iterable<String> = localeCandidates(),
    ): String? {
        if (key.isNullOrBlank()) {
            return null
        }
        localizedText(snapshot, key, localeCandidates)?.let { return it }
        if (net.minecraft.util.text.translation.I18n.canTranslate(key)) {
            return net.minecraft.util.text.translation.I18n.translateToLocal(key)
        }
        return key
    }

    fun localizedBlockTooltip(
        snapshot: TACZRuntimeSnapshot,
        blockId: ResourceLocation,
        localeCandidates: Iterable<String> = localeCandidates(),
    ): String? = localizedText(snapshot, snapshot.blocks[blockId]?.index?.tooltip, localeCandidates)

    fun localizedPackName(
        snapshot: TACZRuntimeSnapshot,
        id: ResourceLocation,
        fallback: String? = id.namespace,
        localeCandidates: Iterable<String> = localeCandidates(),
    ): String? {
        val key = snapshot.packInfos[id.namespace]?.name ?: return fallback
        return translatedOrRaw(snapshot, key, localeCandidates) ?: fallback
    }

    fun resolveGunDisplayId(snapshot: TACZRuntimeSnapshot, gunId: ResourceLocation): ResourceLocation? {
        val displayId = snapshot.guns[gunId]?.index?.display ?: return null
        return displayId.takeIf(snapshot.gunDisplays::containsKey)
    }

    fun resolveAmmoDisplayId(snapshot: TACZRuntimeSnapshot, ammoId: ResourceLocation): ResourceLocation? {
        val displayId = snapshot.ammos[ammoId]?.display ?: return null
        return displayId.takeIf(snapshot.ammoDisplays::containsKey)
    }

    fun resolveAttachmentDisplayId(snapshot: TACZRuntimeSnapshot, attachmentId: ResourceLocation): ResourceLocation? {
        val displayId = snapshot.attachments[attachmentId]?.index?.display ?: return null
        return displayId.takeIf(snapshot.attachmentDisplays::containsKey)
    }

    fun resolveBuiltinAttachmentId(
        snapshot: TACZRuntimeSnapshot,
        gunId: ResourceLocation,
        type: AttachmentType,
    ): ResourceLocation? {
        // 上游 getBuiltInAttachmentId：只返回 display_attachment（字符串写法即为该值），仅用于外观
        return snapshot.guns[gunId]?.data?.builtinAttachments?.get(type.serializedName)?.displayAttachment
    }

    fun resolveGunIronZoom(snapshot: TACZRuntimeSnapshot, gunId: ResourceLocation): Float {
        val displayId = resolveGunDisplayId(snapshot, gunId) ?: return 1.0f
        return snapshot.gunDisplays[displayId]
            ?.raw
            ?.floatValue("iron_zoom")
            ?.coerceAtLeast(1.0f)
            ?: 1.0f
    }

    fun resolveGunLaserConfig(snapshot: TACZRuntimeSnapshot, gunId: ResourceLocation): TACZAttachmentLaserConfigDefinition? {
        val displayId = resolveGunDisplayId(snapshot, gunId) ?: return null
        val laser = snapshot.gunDisplays[displayId]?.raw?.jsonObject("laser") ?: return null
        return TACZAttachmentLaserConfigDefinition(
            defaultColor = parseLaserColor(laser.stringValue("default_color")),
            canEdit = laser.booleanValue("can_edit", defaultValue = true),
            length = laser.intValue("length")
                .takeIf { it > 0 }
                ?: 25,
            width = laser.floatValue("width")
                ?.takeIf { it > 0.0f }
                ?: 0.008f,
            thirdPersonLength = laser.floatValue("third_person_length")
                ?.takeIf { it > 0.0f }
                ?: 2.0f,
            thirdPersonWidth = laser.floatValue("third_person_width")
                ?.takeIf { it > 0.0f }
                ?: 0.008f,
        )
    }

    fun resolveAttachmentZoomLevels(snapshot: TACZRuntimeSnapshot, attachmentId: ResourceLocation): FloatArray? {
        val displayId = resolveAttachmentDisplayId(snapshot, attachmentId) ?: return null
        return resolveZoomLevels(snapshot.attachmentDisplays[displayId])
    }

    internal fun resolveVariantZoomLevels(snapshot: TACZRuntimeSnapshot, variantId: ResourceLocation): FloatArray? =
        resolveZoomLevels(snapshot.attachmentVariantDisplays[snapshot.attachmentVariants[variantId]?.display ?: return null])

    private fun resolveZoomLevels(display: TACZDisplayDefinition?): FloatArray? {
        val zoomValues = display
            ?.raw
            ?.getAsJsonArray("zoom")
            ?.mapNotNull { value -> runCatching { value.asFloat.coerceAtLeast(1.0f) }.getOrNull() }
            .orEmpty()
        return zoomValues.takeIf(List<Float>::isNotEmpty)?.toFloatArray()
    }

    /** 瞄具 display 声明的 1.2.0 功能，用于配件提示（上游 ClientAttachmentIndex.checkDisplay） */
    internal data class OpticFeatures(
        val rangefinder: Boolean,
        val impactPrediction: Boolean,
        /** 热成像模式的语言键后缀；没有热成像时为 null */
        val thermalMode: String?,
        /** 镜内文字的语言键或原文 */
        val texts: List<String>,
    )

    internal fun resolveOpticFeatures(snapshot: TACZRuntimeSnapshot, attachmentId: ResourceLocation): OpticFeatures? {
        val displayId = resolveAttachmentDisplayId(snapshot, attachmentId) ?: return null
        val raw = snapshot.attachmentDisplays[displayId]?.raw ?: return null
        val textShows = raw.jsonObject("text_show")?.entrySet().orEmpty().mapNotNull { (_, value) -> value.takeIf { it.isJsonObject }?.asJsonObject }
        val rangefinders = textShows.mapNotNull { it.jsonObject("rangefinder") }
        return OpticFeatures(
            rangefinder = rangefinders.isNotEmpty(),
            impactPrediction = rangefinders.any { it.booleanValue("show_impact_prediction", defaultValue = false) },
            thermalMode = when (raw.jsonObject("scope_lens")?.stringValue("vision_mode")) {
                "THERMAL_WHITE_HOT" -> "white_hot"
                "THERMAL_BLACK_HOT" -> "black_hot"
                "THERMAL_IRONBOW" -> "ironbow"
                else -> null
            },
            texts = textShows.mapNotNull { it.stringValue("text") },
        )
    }

    fun resolveAttachmentLaserConfig(snapshot: TACZRuntimeSnapshot, attachmentId: ResourceLocation): TACZAttachmentLaserConfigDefinition? {
        val displayId = resolveAttachmentDisplayId(snapshot, attachmentId) ?: return null
        val laser = snapshot.attachmentDisplays[displayId]?.raw?.jsonObject("laser") ?: return null
        return TACZAttachmentLaserConfigDefinition(
            defaultColor = parseLaserColor(laser.stringValue("default_color")),
            canEdit = laser.booleanValue("can_edit", defaultValue = true),
            length = laser.intValue("length")
                .takeIf { it > 0 }
                ?: 25,
            width = laser.floatValue("width")
                ?.takeIf { it > 0.0f }
                ?: 0.008f,
            thirdPersonLength = laser.floatValue("third_person_length")
                ?.takeIf { it > 0.0f }
                ?: 2.0f,
            thirdPersonWidth = laser.floatValue("third_person_width")
                ?.takeIf { it > 0.0f }
                ?: 0.008f,
        )
    }

    fun resolveBlockDisplayId(snapshot: TACZRuntimeSnapshot, blockId: ResourceLocation): ResourceLocation? {
        val displayId = snapshot.blocks[blockId]?.index?.display ?: return null
        return displayId.takeIf(snapshot.blockDisplays::containsKey)
    }

    /**
     * 上游 ContentPackOrder.byNamespace + sort：默认枪包（tacz）在前，其余命名空间按字母顺序，
     * 同一命名空间内按 sort（限制在 0..65536），sort 相同的保持 [hashOrdered] 的顺序。
     */
    private fun <T> Iterable<T>.contentOrdered(id: (T) -> ResourceLocation, sort: (T) -> Int): List<T> =
        hashOrdered(id).sortedWith(compareBy<T, String>(NAMESPACE_ORDER) { id(it).namespace }.thenBy { sort(it).coerceIn(0, 65536) })

    /**
     * 上游把索引放在 HashMap<ResourceLocation, …> 里直接遍历。ResourceLocation.hashCode 在两个版本相同，
     * 用同样的键、同样的放入顺序（路径 → 命名空间）建表，就能得到与上游相同且固定的顺序。
     */
    internal fun <T> Iterable<T>.hashOrdered(id: (T) -> ResourceLocation): List<T> {
        val table = HashMap<ResourceLocation, T>()
        sortedWith(compareBy<T> { id(it).path }.thenBy { id(it).namespace }).forEach { table[id(it)] = it }
        return table.values.toList()
    }

    /** 上游 ContentPackOrder.NAMESPACE_ORDER */
    internal val NAMESPACE_ORDER: Comparator<String> = compareBy<String> { if (it == TACZ_NAMESPACE) 0 else 1 }.thenBy { it }

    fun sortedGuns(snapshot: TACZRuntimeSnapshot): List<TACZLoadedGun> =
        snapshot.guns.values.contentOrdered(TACZLoadedGun::id) { it.index.sort }

    fun sortedAttachments(snapshot: TACZRuntimeSnapshot, includeHidden: Boolean = false): List<TACZLoadedAttachment> =
        snapshot.attachments.values
            .contentOrdered(TACZLoadedAttachment::id) { it.index.sort }
            .filter { includeHidden || !it.index.hidden }

    fun sortedAmmos(snapshot: TACZRuntimeSnapshot): List<Map.Entry<ResourceLocation, TACZAmmoIndexDefinition>> =
        snapshot.ammos.entries.contentOrdered({ it.key }) { it.value.sort }

    fun sortedBlocksForItem(snapshot: TACZRuntimeSnapshot, itemId: ResourceLocation): List<TACZLoadedBlock> =
        sortedBlocks(snapshot).filter { it.index.id == itemId }

    /** 上游 GunSmithTableItem.fillItemCategory：只按枪包排，不看 sort */
    fun sortedBlocks(snapshot: TACZRuntimeSnapshot): List<TACZLoadedBlock> =
        snapshot.blocks.values.hashOrdered(TACZLoadedBlock::id).sortedWith(compareBy(NAMESPACE_ORDER) { it.id.namespace })

    fun workbenchTabs(snapshot: TACZRuntimeSnapshot, blockId: ResourceLocation): List<TACZWorkbenchTabDefinition> =
        snapshot.blocks[blockId]?.data?.tabs.orEmpty()

    fun localizedWorkbenchTabs(
        snapshot: TACZRuntimeSnapshot,
        blockId: ResourceLocation,
        localeCandidates: Iterable<String> = localeCandidates(),
    ): List<String> = workbenchTabs(snapshot, blockId).map { tab ->
        localizedText(snapshot, tab.name, localeCandidates) ?: prettyResourceName(tab.id)
    }

    fun resolveRecipeFilter(snapshot: TACZRuntimeSnapshot, blockId: ResourceLocation): TACZRecipeFilterDefinition? {
        val filterId = snapshot.blocks[blockId]?.data?.filter ?: return null
        return snapshot.recipeFilters[filterId]
    }

    fun visibleRecipeCount(snapshot: TACZRuntimeSnapshot, blockId: ResourceLocation): Int {
        val block = snapshot.blocks[blockId] ?: return 0
        val filter = resolveRecipeFilter(snapshot, blockId)
        if (snapshot.recipes.isEmpty()) {
            return 0
        }
        if (filter == null) {
            return 0
        }
        return snapshot.recipes.keys.count { recipeId -> filter.allows(recipeId) }
    }

    /** 配件 ID 是否属于一组条目（配件 ID 或 `#标签`，标签可以嵌套） */
    internal fun matchesAttachment(snapshot: TACZRuntimeSnapshot, entries: Collection<String>, attachmentId: ResourceLocation): Boolean =
        matchesAttachmentEntries(snapshot, entries, attachmentId, mutableSetOf())

    /** 枪本身（不装转接器时）是否允许这个配件 */
    fun allowsAttachment(snapshot: TACZRuntimeSnapshot, gunId: ResourceLocation, attachmentId: ResourceLocation): Boolean {
        val allowEntries = snapshot.allowAttachmentTags[gunId] ?: return false
        return matchesAttachmentEntries(snapshot, allowEntries, attachmentId, mutableSetOf())
    }

    fun compatibleGunCount(snapshot: TACZRuntimeSnapshot, attachmentId: ResourceLocation): Int =
        snapshot.guns.keys.count { gunId -> allowsAttachment(snapshot, gunId, attachmentId) }

    /** 能装这个配件的枪，按创造栏顺序排列（上游配件提示 Shift 列表）。 */
    fun compatibleGunIds(snapshot: TACZRuntimeSnapshot, attachmentId: ResourceLocation): List<ResourceLocation> =
        sortedGuns(snapshot).asSequence()
            .map(TACZLoadedGun::id)
            .filter { gunId -> allowsAttachment(snapshot, gunId, attachmentId) }
            .toList()

    fun prettyResourceName(id: ResourceLocation): String {
        val path = id.path.substringAfterLast('/')
        return path
            .split('_', '-')
            .filter(String::isNotBlank)
            .joinToString(" ") { segment -> segment.replaceFirstChar { char -> char.titlecase(Locale.ROOT) } }
            .ifBlank { id.toString() }
    }

    private fun matchesAttachmentEntries(
        snapshot: TACZRuntimeSnapshot,
        entries: Collection<String>,
        attachmentId: ResourceLocation,
        visitedTags: MutableSet<ResourceLocation>,
    ): Boolean {
        entries.forEach { value ->
            if (value.startsWith(TAG_PREFIX)) {
                val tagId = runCatching { ResourceLocation(value.substring(TAG_PREFIX.length)) }.getOrNull() ?: return@forEach
                if (!visitedTags.add(tagId)) {
                    return@forEach
                }
                val tagEntries = snapshot.attachmentTags[tagId] ?: return@forEach
                if (matchesAttachmentEntries(snapshot, tagEntries, attachmentId, visitedTags)) {
                    return true
                }
                return@forEach
            }
            val targetId = runCatching { ResourceLocation(value) }.getOrNull() ?: return@forEach
            if (targetId == attachmentId) {
                return true
            }
        }
        return false
    }

    private fun resolveCurrentClientLanguageCode(): String? {
        currentLanguageCodeResolverOverride?.invoke()?.takeIf(String::isNotBlank)?.let { return it }
        return runCatching {
            val minecraftClass = Class.forName("net.minecraft.client.Minecraft")
            val minecraft = minecraftClass.getMethod("getMinecraft").invoke(null) ?: return null
            val gameSettings = minecraftClass.getField("gameSettings").get(minecraft) ?: return null
            gameSettings.javaClass.getField("language").get(gameSettings) as? String
        }.getOrNull()?.takeIf(String::isNotBlank)
    }

    private fun addLocaleCandidates(target: MutableSet<String>, rawLocale: String?) {
        val normalized = normalizeLocale(rawLocale.orEmpty())
        if (normalized.isBlank()) {
            return
        }
        target += normalized
        normalized.substringBefore('_').takeIf { it.isNotBlank() && it != normalized }?.let(target::add)
    }

    private fun normalizeLocale(locale: String): String = locale.lowercase(Locale.ROOT).replace('-', '_')

    private fun parseLaserColor(rawValue: String?): Int {
        val normalized = rawValue?.trim().orEmpty()
        if (normalized.isBlank()) {
            return DEFAULT_LASER_COLOR
        }
        return runCatching { Integer.decode(normalized) and 0xFFFFFF }.getOrDefault(INVALID_LASER_COLOR)
    }

    private const val TAG_PREFIX: String = "#"
    private const val TACZ_NAMESPACE: String = "tacz"
    private const val DEFAULT_LASER_COLOR: Int = 0xFF0000
    private const val INVALID_LASER_COLOR: Int = 0xFFFFFF
    private const val DEFAULT_LOCALE: String = "en_us"
}

private fun JsonObject.jsonObject(key: String): JsonObject? =
    get(key)?.takeIf { it.isJsonObject }?.asJsonObject

private fun JsonObject.stringValue(key: String): String? =
    get(key)?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf(String::isNotBlank)

private fun JsonObject.floatValue(key: String): Float? =
    get(key)?.takeIf { !it.isJsonNull }?.asFloat

private fun JsonObject.booleanValue(key: String, defaultValue: Boolean): Boolean =
    get(key)?.takeIf { !it.isJsonNull }?.asBoolean ?: defaultValue

private fun JsonObject.intValue(key: String): Int =
    get(key)?.takeIf { !it.isJsonNull }?.asInt ?: 0
