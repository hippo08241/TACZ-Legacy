package com.tacz.legacy.common.resource

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonSerializer
import com.google.gson.annotations.SerializedName
import com.google.gson.stream.JsonReader
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.api.modifier.JsonProperty
import com.tacz.legacy.api.modifier.Modifier
import com.tacz.legacy.api.modifier.ModifierEvaluator
import com.tacz.legacy.api.modifier.ParameterizedCachePair
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.Loader
import net.minecraftforge.fml.common.ModContainer
import net.minecraftforge.fml.common.versioning.ArtifactVersion
import net.minecraftforge.fml.common.versioning.VersionParser
import java.io.File
import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.Locale
import java.util.Collections
import java.util.EnumMap
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern
import java.util.zip.ZipFile

internal data class TACZPackMeta(
    @SerializedName("namespace")
    val name: String = "",
    @SerializedName("dependencies")
    val dependencies: LinkedHashMap<String, String> = LinkedHashMap(),
)

internal data class TACZPackInfo(
    @SerializedName("version")
    val version: String = "1.0.0",
    @SerializedName("name")
    val name: String = "custom.tacz.error.no_name",
    @SerializedName("desc")
    val description: String = "",
    @SerializedName("license")
    val license: String = "All Rights Reserved",
    @SerializedName("authors")
    val authors: List<String> = emptyList(),
    @SerializedName("date")
    val date: String = "1919-08-10",
    @SerializedName("url")
    val url: String? = null,
    @SerializedName("logo")
    val logo: String? = null,
) {
    /** 枪包图标的贴图位置（完整路径，上游 getLogo）；没有填命名空间时取枪包自己的 */
    fun logoTexture(namespace: String): ResourceLocation? {
        val raw = logo?.takeIf(String::isNotBlank) ?: return null
        return ResourceLocation(if (':' in raw) raw else "$namespace:$raw")
    }
}

internal data class TACZGunIndexDefinition(
    @SerializedName("name")
    val name: String = "",
    @SerializedName("tooltip")
    val tooltip: String? = null,
    @SerializedName("display")
    val display: ResourceLocation? = null,
    @SerializedName("data")
    val data: ResourceLocation? = null,
    @SerializedName("type")
    val type: String = "",
    @SerializedName("item_type")
    val itemType: String = "modern_kinetic",
    @SerializedName("sort")
    val sort: Int = 0,
)

internal data class TACZAttachmentIndexDefinition(
    @SerializedName("name")
    val name: String = "",
    @SerializedName("tooltip")
    val tooltip: String? = null,
    @SerializedName("display")
    val display: ResourceLocation? = null,
    @SerializedName("data")
    val data: ResourceLocation? = null,
    @SerializedName("type")
    val type: String = "",
    @SerializedName("sort")
    val sort: Int = 0,
    @SerializedName("hidden")
    val hidden: Boolean = false,
    /** 只作为原厂配件存在（上游 1.2.0 AttachmentIndexPOJO.builtin_attachment）。 */
    @SerializedName("builtin_attachment")
    val builtinAttachment: Boolean = false,
)

internal data class TACZAmmoIndexDefinition(
    @SerializedName("name")
    val name: String = "",
    @SerializedName("display")
    val display: ResourceLocation? = null,
    @SerializedName("stack_size")
    val stackSize: Int = 1,
    @SerializedName("tooltip")
    val tooltip: String? = null,
    @SerializedName("sort")
    val sort: Int = 0,
)

internal data class TACZBlockIndexDefinition(
    @SerializedName("name")
    val name: String = "",
    @SerializedName("display")
    val display: ResourceLocation? = null,
    @SerializedName("data")
    val data: ResourceLocation? = null,
    @SerializedName("id")
    val id: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "gun_smith_table"),
    @SerializedName("tooltip")
    val tooltip: String? = null,
    @SerializedName("sort")
    val sort: Int = 0,
)

/** 槽位转接器（上游 SlotAdapterIndexPOJO）：装在枪的配件槽上，改变这个槽能装的配件并抬高配件位置。 */
internal data class TACZSlotAdapterDefinition(
    @SerializedName("name")
    val name: String = "",
    @SerializedName("display")
    val display: ResourceLocation? = null,
    @SerializedName("data")
    val data: ResourceLocation? = null,
    @SerializedName("slot")
    val slot: AttachmentType? = null,
    /** 配件 ID 或 `#标签` */
    @SerializedName("allowed_attachments")
    val allowedAttachments: List<String> = emptyList(),
    @SerializedName("sort")
    val sort: Int = 0,
)

/** 配件外观变体（上游 AttachmentVariantIndexPOJO）。 */
internal data class TACZAttachmentVariantDefinition(
    @SerializedName("name")
    val name: String = "",
    @SerializedName("display")
    val display: ResourceLocation? = null,
    @SerializedName("data")
    val data: ResourceLocation? = null,
    @SerializedName("targets")
    val targets: List<ResourceLocation> = emptyList(),
    @SerializedName("target_tags")
    val targetTags: List<ResourceLocation> = emptyList(),
    @SerializedName("sort")
    val sort: Int = 0,
)

internal data class TACZRecipeFilterDefinition(
    @SerializedName("whitelist")
    val whitelist: List<String> = emptyList(),
    @SerializedName("blacklist")
    val blacklist: List<String> = emptyList(),
) {
    fun allows(recipeId: ResourceLocation): Boolean {
        val value = recipeId.toString()
        val allowed = whitelist.isEmpty() || whitelist.any { pattern -> matchesRecipe(pattern, value) }
        if (!allowed) {
            return false
        }
        return blacklist.none { pattern -> matchesRecipe(pattern, value) }
    }

    private fun matchesRecipe(pattern: String, recipeId: String): Boolean {
        val trimmed = pattern.trim()
        if (trimmed.isEmpty()) {
            return false
        }
        if (trimmed.startsWith("^") || trimmed.endsWith("$")) {
            return runCatching { Pattern.matches(trimmed, recipeId) }.getOrDefault(false)
        }
        return trimmed.equals(recipeId, ignoreCase = true)
    }
}

internal data class TACZWorkbenchTabIconDefinition(
    @SerializedName("item")
    val itemId: ResourceLocation? = null,
    @SerializedName("nbt")
    val nbt: JsonObject? = null,
)

internal data class TACZWorkbenchTabDefinition(
    @SerializedName("id")
    val id: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "misc"),
    @SerializedName("name")
    val name: String? = null,
    @SerializedName("icon")
    val icon: TACZWorkbenchTabIconDefinition? = null,
)

/**
 * gun data 中 builtin_attachments 的一项（上游 BuiltInAttachmentSerializer）。
 * - 字符串（1.1.7 写法）：仅作外观显示的内置配件；
 * - 数组 / 对象（1.1.8 起）：可选的 OEM 配件列表，default_attached 为新枪默认装上的配件，
 *   display_attachment 为未装配件时的外观，show_icon 控制改装界面是否列出。
 */
internal data class TACZBuiltinAttachmentDefinition(
    val attachments: List<ResourceLocation>,
    val defaultAttachment: ResourceLocation?,
    val displayAttachment: ResourceLocation?,
    val showIcon: Boolean,
) {
    companion object {
        fun parse(element: JsonElement): TACZBuiltinAttachmentDefinition {
            if (element.isJsonPrimitive && element.asJsonPrimitive.isString) {
                val id = ResourceLocation(element.asString)
                return TACZBuiltinAttachmentDefinition(listOf(id), defaultAttachment = null, displayAttachment = id, showIcon = false)
            }
            if (element.isJsonArray) {
                return TACZBuiltinAttachmentDefinition(parseIds(element), defaultAttachment = null, displayAttachment = null, showIcon = true)
            }
            require(element.isJsonObject) { "builtin attachment must be a string, array, or object" }
            val obj = element.asJsonObject
            val attachments = obj.get("attachments")?.let(::parseIds).orEmpty().toMutableList()
            val defaultAttachment = (obj.get("default_attached") ?: obj.get("default"))
                ?.takeIf { !it.isJsonNull }
                ?.let { ResourceLocation(it.asString) }
            if (defaultAttachment != null && defaultAttachment !in attachments) {
                attachments += defaultAttachment
            }
            val displayAttachment = obj.get("display_attachment")?.takeIf { !it.isJsonNull }?.let { ResourceLocation(it.asString) }
            val showIcon = obj.get("show_icon")?.takeIf { !it.isJsonNull }?.asBoolean ?: true
            return TACZBuiltinAttachmentDefinition(attachments, defaultAttachment, displayAttachment, showIcon)
        }

        private fun parseIds(element: JsonElement): List<ResourceLocation> = when {
            element.isJsonArray -> element.asJsonArray.map { ResourceLocation(it.asString) }
            element.isJsonPrimitive && element.asJsonPrimitive.isString -> listOf(ResourceLocation(element.asString))
            else -> throw IllegalArgumentException("builtin attachments must be a string or string array")
        }
    }
}

internal data class TACZGunDataDefinition(
    val raw: JsonObject,
    val ammoId: ResourceLocation?,
    val ammoAmount: Int,
    val extendedMagAmmoAmount: IntArray?,
    val roundsPerMinute: Int,
    val weight: Float,
    val aimTime: Float,
    val allowAttachmentTypes: List<String>,
    /** 这把枪专属的配件数据（exclusive_attachments），整体替换配件自身的 data。 */
    val exclusiveAttachments: Map<ResourceLocation, TACZAttachmentDataDefinition> = emptyMap(),
    /** builtin_attachments，键为配件槽类型的序列化名（scope、stock …）。 */
    val builtinAttachments: Map<String, TACZBuiltinAttachmentDefinition> = emptyMap(),
) {
    /**
     * 拉平后的战斗参数。快照不可变，所以每个定义只解析一次；
     * 重载枪包会生成新的定义对象，缓存随旧快照一起丢弃。
     */
    internal val combatData: GunCombatData by lazy { GunCombatData.fromRawJson(raw, this) }

    internal val allowedAttachments: Set<AttachmentType> by lazy { allowAttachmentTypes.mapTo(HashSet(), AttachmentType::fromSerializedName) }

    /**
     * 提前读一遍游戏过程中才会用到的字段。格式不对时在加载阶段就抛出异常，由加载器记录并只跳过这把枪，
     * 与上游 Gson 一次读完整个 GunData 的结果相同；否则会在每次用到这把枪时抛出，让游戏崩溃。
     */
    internal fun requireReadable(): TACZGunDataDefinition = apply {
        combatData
        allowedAttachments
        FireMode.values().forEach { TACZGunPropertyResolver.parseFireModeAdjust(raw, it) }
        TACZGunPropertyResolver.parseRecoilDefaults(raw)
        GunPropertyCache.RecoilPushData.fromJson(raw.get("recoil_push"))
    }
}

internal data class TACZAttachmentDataDefinition(
    val raw: JsonObject,
    val weight: Float,
    val extendedMagLevel: Int,
    val modifiers: Map<String, JsonProperty<*>>,
) {
    /** 配件近战参数（刺刀等），同样只解析一次。 */
    internal val meleeData: AttachmentMeleeCombatData? by lazy { AttachmentMeleeCombatData.fromRawJson(raw) }

    /** 与 [TACZGunDataDefinition.requireReadable] 相同 */
    internal fun requireReadable(): TACZAttachmentDataDefinition = apply {
        meleeData
        GunPropertyCache.RecoilPushData.fromJson(raw.get("recoil_push"))
    }
}

internal data class TACZBlockDataDefinition(
    val raw: JsonObject,
    val filter: ResourceLocation,
    val tabs: List<TACZWorkbenchTabDefinition>,
)

internal data class TACZDisplayDefinition(
    val id: ResourceLocation,
    val raw: JsonObject,
) {
    /** 瞄具各档的倍率，没有写时为 null。瞄准时每帧读取，所以只解析一次；不要修改数组 */
    internal val zoomLevels: FloatArray? by lazy {
        (raw.get("zoom") as? JsonArray)
            ?.mapNotNull { value -> runCatching { value.asFloat.coerceAtLeast(1.0f) }.getOrNull() }
            ?.takeIf(List<Float>::isNotEmpty)?.toFloatArray()
    }
}

internal data class TACZRecipeDefinition(
    val id: ResourceLocation,
    val raw: JsonObject,
)

internal data class TACZRecoilModifierValue(
    val pitch: Modifier = Modifier(),
    val yaw: Modifier = Modifier(),
)

internal data class TACZIgniteValue(
    @SerializedName("entity")
    val igniteEntity: Boolean = false,
    @SerializedName("block")
    val igniteBlock: Boolean = false,
)

internal data class TACZLoadedPack(
    val meta: TACZPackMeta,
    val sourceFile: File,
    val infoByNamespace: Map<String, TACZPackInfo>,
)

internal data class TACZLoadedGun(
    val id: ResourceLocation,
    val index: TACZGunIndexDefinition,
    val data: TACZGunDataDefinition,
)

internal data class TACZLoadedAttachment(
    val id: ResourceLocation,
    val index: TACZAttachmentIndexDefinition,
    val data: TACZAttachmentDataDefinition,
)

internal data class TACZLoadedBlock(
    val id: ResourceLocation,
    val index: TACZBlockIndexDefinition,
    val data: TACZBlockDataDefinition,
)

internal data class TACZRuntimeSnapshot(
    val packs: Map<String, TACZLoadedPack>,
    val packInfos: Map<String, TACZPackInfo>,
    val guns: Map<ResourceLocation, TACZLoadedGun>,
    val attachments: Map<ResourceLocation, TACZLoadedAttachment>,
    val ammos: Map<ResourceLocation, TACZAmmoIndexDefinition>,
    val blocks: Map<ResourceLocation, TACZLoadedBlock>,
    val recipes: Map<ResourceLocation, TACZRecipeDefinition>,
    val recipeFilters: Map<ResourceLocation, TACZRecipeFilterDefinition>,
    val attachmentTags: Map<ResourceLocation, Set<String>>,
    val allowAttachmentTags: Map<ResourceLocation, Set<String>>,
    val gunDisplays: Map<ResourceLocation, TACZDisplayDefinition>,
    val ammoDisplays: Map<ResourceLocation, TACZDisplayDefinition>,
    val attachmentDisplays: Map<ResourceLocation, TACZDisplayDefinition>,
    val blockDisplays: Map<ResourceLocation, TACZDisplayDefinition>,
    val slotAdapters: Map<ResourceLocation, TACZSlotAdapterDefinition> = emptyMap(),
    val slotAdapterDisplays: Map<ResourceLocation, TACZDisplayDefinition> = emptyMap(),
    val attachmentVariants: Map<ResourceLocation, TACZAttachmentVariantDefinition> = emptyMap(),
    val attachmentVariantDisplays: Map<ResourceLocation, TACZDisplayDefinition> = emptyMap(),
    /** 向战利品表追加的掉落；不同枪包里同名的文件都生效 */
    val lootInjections: List<TACZLootInjectionDefinition> = emptyList(),
    /** 新版格式的进度，由 GunPackAdvancements 转换 */
    val advancements: Map<ResourceLocation, JsonObject> = emptyMap(),
    /** 附加内容使用的数据文件，按类型分开 */
    val addonData: Map<TACZPackEntryType, Map<ResourceLocation, JsonObject>> = emptyMap(),
    val translations: Map<String, Map<String, String>>,
    val dataScripts: Map<ResourceLocation, String>,
    val issues: List<String>,
    /** 同步给远程客户端的条目原文；多人客户端应用服务器数据后为服务器的条目。 */
    val syncEntries: List<TACZPackSyncEntry> = emptyList(),
) {
    private val gunIdsByItemType: Map<String, List<ResourceLocation>> by lazy {
        guns.values
            .sortedWith(compareBy<TACZLoadedGun> { it.index.sort.coerceIn(0, 65536) }.thenBy { it.id.toString() })
            .groupBy { it.index.itemType }
            .mapValues { (_, values) -> values.map(TACZLoadedGun::id) }
    }

    fun resolveDefaultGunId(itemType: String): ResourceLocation? = gunIdsByItemType[itemType]?.firstOrNull()

    /**
     * 某把枪上实际生效的配件数据：优先取枪的 exclusive_attachments，否则用配件自身数据。
     * 对应上游 AttachmentDataUtils 中 `gunData.getExclusiveAttachments().get(id)` 的回退逻辑。
     */
    fun attachmentDataFor(gunId: ResourceLocation?, attachmentId: ResourceLocation): TACZAttachmentDataDefinition? {
        val exclusive = gunId?.let { guns[it]?.data?.exclusiveAttachments?.get(attachmentId) }
        return exclusive ?: attachments[attachmentId]?.data
    }

    fun gunItemTypes(): Set<String> = gunIdsByItemType.keys

    companion object {
        val EMPTY: TACZRuntimeSnapshot = TACZRuntimeSnapshot(
            packs = emptyMap(),
            packInfos = emptyMap(),
            guns = emptyMap(),
            attachments = emptyMap(),
            ammos = emptyMap(),
            blocks = emptyMap(),
            recipes = emptyMap(),
            recipeFilters = emptyMap(),
            attachmentTags = emptyMap(),
            allowAttachmentTags = emptyMap(),
            gunDisplays = emptyMap(),
            ammoDisplays = emptyMap(),
            attachmentDisplays = emptyMap(),
            blockDisplays = emptyMap(),
            translations = emptyMap(),
            dataScripts = emptyMap(),
            issues = emptyList(),
        )
    }
}

/**
 * 当前生效的枪包快照。
 *
 * - [localSnapshot]：本机磁盘上枪包的扫描结果（服务端、单人游戏、客户端启动时都来自这里）。
 * - [remoteData]：连接远程服务器时由服务器同步来的逻辑数据（枪/配件/弹药/方块索引与数据、配方、标签）。
 * - 对外的 [snapshot] = 本地快照，若有远程数据则用远程数据替换逻辑部分；显示资源、翻译、数据脚本始终来自本地。
 *
 * 快照本身不可变，读取无锁；写入（重载/应用/清除远程数据）串行化。
 */
internal object TACZGunPackRuntimeRegistry {
    private val writeLock = Any()

    @Volatile
    private var snapshot: TACZRuntimeSnapshot = TACZRuntimeSnapshot.EMPTY

    @Volatile
    private var localSnapshot: TACZRuntimeSnapshot = TACZRuntimeSnapshot.EMPTY

    @Volatile
    private var remoteData: TACZRuntimeSnapshot? = null

    internal fun reload(gameDirectory: File): TACZRuntimeSnapshot {
        val packsRoot = File(gameDirectory, TACZLegacy.MOD_ID).apply { mkdirs() }
        synchronized(writeLock) {
            val loaded = try {
                TACZGunPackScanner.scan(packsRoot)
            } catch (throwable: Throwable) {
                val issue = "Gun pack reload failed; keeping previous runtime snapshot (${throwable.message ?: throwable.javaClass.simpleName})."
                TACZLegacy.logger.error("[GunPackRuntime] {}", issue, throwable)
                localSnapshot.copy(issues = localSnapshot.issues + issue)
            }
            localSnapshot = loaded
            publish()
            logSnapshotSummary(loaded)
            return snapshot
        }
    }

    /** 由同步条目重放出远程服务器的逻辑数据（纯计算，可在网络线程调用）。 */
    internal fun buildRemoteData(entries: List<TACZPackSyncEntry>): TACZRuntimeSnapshot {
        val accumulator = TACZPackAccumulator()
        entries.forEach { entry ->
            try {
                accumulator.accept(entry.type, entry.id, entry.text)
            } catch (throwable: Throwable) {
                accumulator.issues += "Failed to parse synced ${entry.type} ${entry.id} (${throwable.message})"
            }
        }
        return accumulator.build()
    }

    /** 连接远程服务器后应用服务器的枪包数据。 */
    internal fun applyRemoteData(remote: TACZRuntimeSnapshot): TACZRuntimeSnapshot {
        synchronized(writeLock) {
            remoteData = remote
            publish()
            return snapshot
        }
    }

    /** 断开远程服务器后恢复本地数据；之前没有远程数据时返回 false。 */
    internal fun clearRemoteData(): Boolean {
        synchronized(writeLock) {
            if (remoteData == null) {
                return false
            }
            remoteData = null
            publish()
            return true
        }
    }

    internal fun hasRemoteData(): Boolean = remoteData != null

    internal fun getLocalSnapshot(): TACZRuntimeSnapshot = localSnapshot

    private fun publish(): Unit {
        val remote = remoteData
        snapshot = if (remote == null) localSnapshot else mergeRemote(localSnapshot, remote)
    }

    private fun mergeRemote(local: TACZRuntimeSnapshot, remote: TACZRuntimeSnapshot): TACZRuntimeSnapshot = local.copy(
        guns = remote.guns,
        attachments = remote.attachments,
        ammos = remote.ammos,
        blocks = remote.blocks,
        recipes = remote.recipes,
        recipeFilters = remote.recipeFilters,
        attachmentTags = remote.attachmentTags,
        allowAttachmentTags = remote.allowAttachmentTags,
        slotAdapters = remote.slotAdapters,
        attachmentVariants = remote.attachmentVariants,
        addonData = remote.addonData,
        syncEntries = remote.syncEntries,
        issues = local.issues + remote.issues,
    )

    private fun logSnapshotSummary(loaded: TACZRuntimeSnapshot): Unit {
        TACZLegacy.logger.info(
            "[GunPackRuntime] Loaded {} pack(s), {} gun(s), {} attachment(s), {} ammo index(es), {} block index(es).",
            loaded.packs.size,
            loaded.guns.size,
            loaded.attachments.size,
            loaded.ammos.size,
            loaded.blocks.size,
        )
        if (loaded.issues.isNotEmpty()) {
            loaded.issues.forEach { issue -> TACZLegacy.logger.warn("[GunPackRuntime] {}", issue) }
        }
    }

    internal fun getSnapshot(): TACZRuntimeSnapshot = snapshot

    @JvmStatic
    fun currentSnapshotForJava(): TACZRuntimeSnapshot = snapshot

    internal fun clearForTests(): Unit {
        synchronized(writeLock) {
            localSnapshot = TACZRuntimeSnapshot.EMPTY
            remoteData = null
            snapshot = TACZRuntimeSnapshot.EMPTY
        }
    }
}

/**
 * 枪包中以资源 ID 为键的条目类型。
 * gunpack_info（键为命名空间）与 lang（键为语言）不属于这里，由扫描器单独处理。
 */
internal enum class TACZPackEntryType(
    regex: String,
    /** 多人游戏时由服务器同步给客户端的逻辑数据（对应上游 ServerMessageSyncGunPack 的 DataType）。 */
    val synced: Boolean,
) {
    GUN_INDEX("^data/([a-z0-9_.-]+)/index/guns/([\\w/.-]+)\\.json$", synced = true),
    GUN_DATA("^data/([a-z0-9_.-]+)/data/guns/([\\w/.-]+)\\.json$", synced = true),
    ATTACHMENT_INDEX("^data/([a-z0-9_.-]+)/index/attachments/([\\w/.-]+)\\.json$", synced = true),
    ATTACHMENT_DATA("^data/([a-z0-9_.-]+)/data/attachments/([\\w/.-]+)\\.json$", synced = true),
    AMMO_INDEX("^data/([a-z0-9_.-]+)/index/ammo/([\\w/.-]+)\\.json$", synced = true),
    BLOCK_INDEX("^data/([a-z0-9_.-]+)/index/blocks/([\\w/.-]+)\\.json$", synced = true),
    BLOCK_DATA("^data/([a-z0-9_.-]+)/data/blocks/([\\w/.-]+)\\.json$", synced = true),
    RECIPE("^data/([a-z0-9_.-]+)/recipes/([\\w/.-]+)\\.json$", synced = true),
    RECIPE_FILTER("^data/([a-z0-9_.-]+)/recipe_filters/([\\w/.-]+)\\.json$", synced = true),
    ATTACHMENT_TAG("^data/([a-z0-9_.-]+)/tacz_tags/([\\w/.-]+)\\.json$", synced = true),
    SLOT_ADAPTER_INDEX("^data/([a-z0-9_.-]+)/index/slot_adapters/([\\w/.-]+)\\.json$", synced = true),
    SLOT_ADAPTER_DATA("^data/([a-z0-9_.-]+)/data/slot_adapters/([\\w/.-]+)\\.json$", synced = true),
    ATTACHMENT_VARIANT_INDEX("^data/([a-z0-9_.-]+)/index/attachment_variants/([\\w/.-]+)\\.json$", synced = true),
    LOOT_INJECTION("^data/([a-z0-9_.-]+)/tacz_loot_injectors/([\\w/.-]+)\\.json$", synced = false),
    ADVANCEMENT("^data/([a-z0-9_.-]+)/advancements/([\\w/.-]+)\\.json$", synced = false),
    ATTACHMENT_VARIANT_DATA("^data/([a-z0-9_.-]+)/data/attachment_variants/([\\w/.-]+)\\.json$", synced = true),
    // 显示资源与数据脚本留在客户端本地：客户端渲染用自己的资源，脚本只在服务端运行
    GUN_DISPLAY("^assets/([a-z0-9_.-]+)/display/guns/([\\w/.-]+)\\.json$", synced = false),
    AMMO_DISPLAY("^assets/([a-z0-9_.-]+)/display/ammo/([\\w/.-]+)\\.json$", synced = false),
    ATTACHMENT_DISPLAY("^assets/([a-z0-9_.-]+)/display/attachments/([\\w/.-]+)\\.json$", synced = false),
    BLOCK_DISPLAY("^assets/([a-z0-9_.-]+)/display/blocks/([\\w/.-]+)\\.json$", synced = false),
    SLOT_ADAPTER_DISPLAY("^assets/([a-z0-9_.-]+)/display/slot_adapters/([\\w/.-]+)\\.json$", synced = false),
    ATTACHMENT_VARIANT_DISPLAY("^assets/([a-z0-9_.-]+)/display/attachment_variants/([\\w/.-]+)\\.json$", synced = false),
    DATA_SCRIPT("^data/([a-z0-9_.-]+)/scripts/([\\w/.-]+)\\.lua$", synced = false),
    // 附加内容的数据，由 com.tacz.legacy.addon 里对应的附加内容解释
    ADDON_DURABILITY("^data/([a-z0-9_.-]+)/gundb/([\\w/.-]+)\\.json$", synced = true),
    ADDON_BULLET_INTERACTION("^data/([a-z0-9_.-]+)/bullet_interactions/([\\w/.-]+)\\.json$", synced = false),
    ADDON_BULLET_PARTICLE("^data/([a-z0-9_.-]+)/bullet_particles/([\\w/.-]+)\\.json$", synced = false),
    // 客户端要知道有没有掠过的声音，以免与自己的重复
    ADDON_BULLET_SOUND("^data/([a-z0-9_.-]+)/bullet_sounds/([\\w/.-]+)\\.json$", synced = true),
    ADDON_MELEE_INTERACTION("^data/([a-z0-9_.-]+)/melee_interactions/([\\w/.-]+)\\.json$", synced = false),
    ADDON_BLOCK_TAG("^data/([a-z0-9_.-]+)/tags/blocks/([\\w/.-]+)\\.json$", synced = false),
    ADDON_ENTITY_TAG("^data/([a-z0-9_.-]+)/tags/entity_types/([\\w/.-]+)\\.json$", synced = false),
    ;

    private val pattern: Pattern = Pattern.compile(regex, Pattern.CASE_INSENSITIVE)

    /** 条目路径属于本类型时返回其资源 ID，否则返回 null。 */
    fun resourceIdOf(entryName: String): ResourceLocation? {
        val matcher = pattern.matcher(entryName)
        return if (matcher.matches()) ResourceLocation(matcher.group(1), matcher.group(2)) else null
    }

    companion object {
        private val ALL: Array<TACZPackEntryType> = values()

        fun match(entryName: String): Pair<TACZPackEntryType, ResourceLocation>? {
            for (type in ALL) {
                val id = type.resourceIdOf(entryName) ?: continue
                return type to id
            }
            return null
        }
    }
}

/** 一条需要同步给远程客户端的枪包条目（原文），客户端按顺序重放即可得到与服务器相同的数据。 */
internal data class TACZPackSyncEntry(
    val type: TACZPackEntryType,
    val id: ResourceLocation,
    val text: String,
)

/**
 * 扫描期间按加载顺序累积枪包条目（后加载的同 ID 条目覆盖先加载的，标签条目合并），
 * 最后由 [build] 链接索引与数据并组装成不可变的 [TACZRuntimeSnapshot]。
 */
internal class TACZPackAccumulator {
    val packs = LinkedHashMap<String, TACZLoadedPack>()
    val packInfos = LinkedHashMap<String, TACZPackInfo>()
    val gunIndices = LinkedHashMap<ResourceLocation, TACZGunIndexDefinition>()
    val gunData = LinkedHashMap<ResourceLocation, TACZGunDataDefinition>()
    val attachmentIndices = LinkedHashMap<ResourceLocation, TACZAttachmentIndexDefinition>()
    val attachmentData = LinkedHashMap<ResourceLocation, TACZAttachmentDataDefinition>()
    val ammoIndices = LinkedHashMap<ResourceLocation, TACZAmmoIndexDefinition>()
    val blockIndices = LinkedHashMap<ResourceLocation, TACZBlockIndexDefinition>()
    val blockData = LinkedHashMap<ResourceLocation, TACZBlockDataDefinition>()
    val recipes = LinkedHashMap<ResourceLocation, TACZRecipeDefinition>()
    val recipeFilters = LinkedHashMap<ResourceLocation, TACZRecipeFilterDefinition>()
    val attachmentTags = LinkedHashMap<ResourceLocation, LinkedHashSet<String>>()
    val allowAttachmentTags = LinkedHashMap<ResourceLocation, LinkedHashSet<String>>()
    val gunDisplays = LinkedHashMap<ResourceLocation, TACZDisplayDefinition>()
    val ammoDisplays = LinkedHashMap<ResourceLocation, TACZDisplayDefinition>()
    val attachmentDisplays = LinkedHashMap<ResourceLocation, TACZDisplayDefinition>()
    val blockDisplays = LinkedHashMap<ResourceLocation, TACZDisplayDefinition>()
    val slotAdapterIndices = LinkedHashMap<ResourceLocation, TACZSlotAdapterDefinition>()
    val slotAdapterDisplays = LinkedHashMap<ResourceLocation, TACZDisplayDefinition>()
    val attachmentVariantIndices = LinkedHashMap<ResourceLocation, TACZAttachmentVariantDefinition>()
    val attachmentVariantDisplays = LinkedHashMap<ResourceLocation, TACZDisplayDefinition>()
    val lootInjections = ArrayList<TACZLootInjectionDefinition>()
    val advancements = LinkedHashMap<ResourceLocation, JsonObject>()
    val addonData = EnumMap<TACZPackEntryType, LinkedHashMap<ResourceLocation, JsonObject>>(TACZPackEntryType::class.java)
    /** 上游的 SlotAdapterData / VariantData 目前没有字段，只检查索引引用的文件存在 */
    val slotAdapterData = LinkedHashSet<ResourceLocation>()
    val attachmentVariantData = LinkedHashSet<ResourceLocation>()
    val translations = LinkedHashMap<String, LinkedHashMap<String, String>>()
    val dataScripts = LinkedHashMap<ResourceLocation, String>()
    val issues = mutableListOf<String>()
    /** 解析成功的同步类条目，保持加载顺序（覆盖与标签合并依赖顺序）。 */
    val syncEntries = ArrayList<TACZPackSyncEntry>()

    /** 解析一个条目并放入对应集合；解析失败时抛出异常，由调用方记录。 */
    fun accept(type: TACZPackEntryType, id: ResourceLocation, text: String): Unit {
        acceptParsed(type, id, text)
        if (type.synced) {
            syncEntries += TACZPackSyncEntry(type, id, text)
        }
    }

    private fun acceptParsed(type: TACZPackEntryType, id: ResourceLocation, text: String): Unit {
        when (type) {
            TACZPackEntryType.GUN_INDEX -> gunIndices[id] = TACZJson.fromJson(text, TACZGunIndexDefinition::class.java)
            TACZPackEntryType.GUN_DATA -> gunData[id] = parseGunData(id, TACZJson.parseDefinition(text)).requireReadable()
            TACZPackEntryType.ATTACHMENT_INDEX -> attachmentIndices[id] = TACZJson.fromJson(text, TACZAttachmentIndexDefinition::class.java)
            TACZPackEntryType.ATTACHMENT_DATA -> attachmentData[id] = parseAttachmentData(TACZJson.parseDefinition(text))
            TACZPackEntryType.AMMO_INDEX -> {
                val index = TACZJson.fromJson(text, TACZAmmoIndexDefinition::class.java)
                ammoIndices[id] = index.copy(stackSize = index.stackSize.coerceAtLeast(1))
            }
            TACZPackEntryType.BLOCK_INDEX -> blockIndices[id] = TACZJson.fromJson(text, TACZBlockIndexDefinition::class.java)
            TACZPackEntryType.BLOCK_DATA -> blockData[id] = parseBlockData(TACZJson.parseObject(text))
            TACZPackEntryType.RECIPE -> recipes[id] = TACZRecipeDefinition(id, TACZJson.parseObject(text))
            TACZPackEntryType.RECIPE_FILTER -> recipeFilters[id] = TACZJson.fromJson(text, TACZRecipeFilterDefinition::class.java)
            TACZPackEntryType.ATTACHMENT_TAG -> {
                val values = parseTagEntries(text)
                val normalizedPath = id.path.removePrefix(ATTACHMENT_TAG_ROOT_PREFIX)
                if (normalizedPath.startsWith(ALLOW_ATTACHMENT_PREFIX) && normalizedPath.length > ALLOW_ATTACHMENT_PREFIX.length) {
                    val gunId = ResourceLocation(id.namespace, normalizedPath.substring(ALLOW_ATTACHMENT_PREFIX.length))
                    mergeTagEntries(allowAttachmentTags, gunId, values)
                } else {
                    mergeTagEntries(attachmentTags, ResourceLocation(id.namespace, normalizedPath), values)
                }
            }
            TACZPackEntryType.GUN_DISPLAY -> gunDisplays[id] = TACZDisplayDefinition(id, TACZJson.parseObject(text))
            TACZPackEntryType.AMMO_DISPLAY -> ammoDisplays[id] = TACZDisplayDefinition(id, TACZJson.parseObject(text))
            TACZPackEntryType.ATTACHMENT_DISPLAY -> attachmentDisplays[id] = TACZDisplayDefinition(id, TACZJson.parseObject(text))
            TACZPackEntryType.BLOCK_DISPLAY -> blockDisplays[id] = TACZDisplayDefinition(id, TACZJson.parseObject(text))
            TACZPackEntryType.SLOT_ADAPTER_INDEX -> slotAdapterIndices[id] = TACZJson.fromJson(text, TACZSlotAdapterDefinition::class.java)
            TACZPackEntryType.SLOT_ADAPTER_DATA -> slotAdapterData += id.also { TACZJson.parseObject(text) }
            TACZPackEntryType.SLOT_ADAPTER_DISPLAY -> slotAdapterDisplays[id] = TACZDisplayDefinition(id, TACZJson.parseObject(text))
            TACZPackEntryType.ATTACHMENT_VARIANT_INDEX ->
                attachmentVariantIndices[id] = TACZJson.fromJson(text, TACZAttachmentVariantDefinition::class.java)
            TACZPackEntryType.ATTACHMENT_VARIANT_DATA -> attachmentVariantData += id.also { TACZJson.parseObject(text) }
            TACZPackEntryType.ATTACHMENT_VARIANT_DISPLAY -> attachmentVariantDisplays[id] = TACZDisplayDefinition(id, TACZJson.parseObject(text))
            TACZPackEntryType.LOOT_INJECTION -> lootInjections += TACZLootInjectionDefinition.parse(id, TACZJson.parseObject(text))
            TACZPackEntryType.ADVANCEMENT -> advancements[id] = TACZJson.parseObject(text)
            TACZPackEntryType.DATA_SCRIPT -> dataScripts[id] = text
            TACZPackEntryType.ADDON_DURABILITY, TACZPackEntryType.ADDON_BULLET_INTERACTION, TACZPackEntryType.ADDON_BULLET_PARTICLE,
            TACZPackEntryType.ADDON_BULLET_SOUND, TACZPackEntryType.ADDON_MELEE_INTERACTION,
            -> addonData.getOrPut(type, ::LinkedHashMap)[id] = TACZJson.parseDefinition(text)
            TACZPackEntryType.ADDON_BLOCK_TAG, TACZPackEntryType.ADDON_ENTITY_TAG ->
                addonData.getOrPut(type, ::LinkedHashMap).merge(id, TACZJson.parseObject(text), ::mergeVanillaTag)
        }
    }

    /** 几个枪包里的同一个原版标签合在一起，除非后面的写了 replace */
    private fun mergeVanillaTag(earlier: JsonObject, later: JsonObject): JsonObject {
        if (later.get("replace")?.asBoolean == true) {
            return later
        }
        val values = JsonArray()
        for (tag in listOf(earlier, later)) {
            (tag.get("values") as? JsonArray)?.let(values::addAll)
        }
        return JsonObject().apply { add("values", values) }
    }

    /** 链接索引与数据（缺数据/缺类型的索引记为问题并跳过），组装快照。 */
    fun build(): TACZRuntimeSnapshot {
        val guns = LinkedHashMap<ResourceLocation, TACZLoadedGun>()
        gunIndices.entries
            .sortedWith(compareBy<Map.Entry<ResourceLocation, TACZGunIndexDefinition>> { it.value.sort.coerceIn(0, 65536) }.thenBy { it.key.toString() })
            .forEach { (id, index) ->
                val dataId = index.data
                val data = dataId?.let(gunData::get)
                if (data == null) {
                    issues += "Gun index $id references missing data ${dataId ?: "<null>"}."
                    return@forEach
                }
                if (index.type.isBlank()) {
                    issues += "Gun index $id is missing type field."
                    return@forEach
                }
                guns[id] = TACZLoadedGun(id = id, index = index.copy(sort = index.sort.coerceIn(0, 65536)), data = data)
            }

        val attachments = LinkedHashMap<ResourceLocation, TACZLoadedAttachment>()
        attachmentIndices.entries
            .sortedWith(compareBy<Map.Entry<ResourceLocation, TACZAttachmentIndexDefinition>> { it.value.sort.coerceIn(0, 65536) }.thenBy { it.key.toString() })
            .forEach { (id, index) ->
                val dataId = index.data
                val data = dataId?.let(attachmentData::get)
                if (data == null) {
                    issues += "Attachment index $id references missing data ${dataId ?: "<null>"}."
                    return@forEach
                }
                if (index.type.isBlank()) {
                    issues += "Attachment index $id is missing type field."
                    return@forEach
                }
                attachments[id] = TACZLoadedAttachment(id = id, index = index.copy(sort = index.sort.coerceIn(0, 65536)), data = data)
            }

        val blocks = LinkedHashMap<ResourceLocation, TACZLoadedBlock>()
        blockIndices.entries
            .sortedWith(compareBy<Map.Entry<ResourceLocation, TACZBlockIndexDefinition>> { it.value.sort.coerceIn(0, 65536) }.thenBy { it.key.toString() })
            .forEach { (id, index) ->
                val dataId = index.data
                val data = dataId?.let(blockData::get)
                if (data == null) {
                    issues += "Block index $id references missing data ${dataId ?: "<null>"}."
                    return@forEach
                }
                blocks[id] = TACZLoadedBlock(id = id, index = index.copy(sort = index.sort.coerceIn(0, 65536)), data = data)
            }

        val slotAdapters = slotAdapterIndices.filter { (id, index) ->
            val problem = when {
                index.display == null -> "is missing display field"
                index.slot == null || index.slot == AttachmentType.NONE -> "has no valid slot"
                index.data !in slotAdapterData -> "references missing data ${index.data}"
                else -> null
            }
            problem?.let { issues += "Slot adapter index $id $it." }
            problem == null
        }
        val attachmentVariants = attachmentVariantIndices.filter { (id, index) ->
            val problem = when {
                index.display == null -> "is missing display field"
                index.data !in attachmentVariantData -> "references missing data ${index.data}"
                else -> null
            }
            problem?.let { issues += "Attachment variant index $id $it." }
            problem == null
        }

        return TACZRuntimeSnapshot(
            packs = packs.toMap(),
            packInfos = packInfos.toMap(),
            guns = guns.toMap(),
            attachments = attachments.toMap(),
            ammos = ammoIndices.toMap(),
            blocks = blocks.toMap(),
            recipes = recipes.toMap(),
            recipeFilters = recipeFilters.toMap(),
            attachmentTags = attachmentTags.mapValues { (_, values) -> values.toSet() },
            allowAttachmentTags = allowAttachmentTags.mapValues { (_, values) -> values.toSet() },
            gunDisplays = gunDisplays.toMap(),
            ammoDisplays = ammoDisplays.toMap(),
            attachmentDisplays = attachmentDisplays.toMap(),
            blockDisplays = blockDisplays.toMap(),
            slotAdapters = slotAdapters,
            slotAdapterDisplays = slotAdapterDisplays.toMap(),
            attachmentVariants = attachmentVariants,
            attachmentVariantDisplays = attachmentVariantDisplays.toMap(),
            lootInjections = lootInjections.toList(),
            advancements = advancements.toMap(),
            addonData = addonData.mapValues { (_, values) -> values.toMap() },
            dataScripts = dataScripts.toMap(),
            translations = translations.mapValues { (_, values) -> values.toMap() },
            issues = issues.toList(),
            syncEntries = syncEntries.toList(),
        )
    }

    private fun parseAttachmentData(jsonObject: JsonObject): TACZAttachmentDataDefinition = TACZAttachmentDataDefinition(
        raw = jsonObject,
        weight = jsonObject.floatValue("weight"),
        extendedMagLevel = jsonObject.intValue("extended_mag_level"),
        modifiers = TACZAttachmentModifierRegistry.readModifiers(jsonObject),
    ).requireReadable()

    /** exclusive_attachments 的每一项与配件 data 文件结构相同；单项解析失败只跳过该项。 */
    private fun parseExclusiveAttachments(gunDataId: ResourceLocation, jsonObject: JsonObject): Map<ResourceLocation, TACZAttachmentDataDefinition> {
        val exclusive = jsonObject.getAsJsonObject("exclusive_attachments") ?: return emptyMap()
        val result = LinkedHashMap<ResourceLocation, TACZAttachmentDataDefinition>()
        exclusive.entrySet().forEach { (key, value) ->
            try {
                val attachmentJson = value.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                result[ResourceLocation(key)] = parseAttachmentData(attachmentJson)
            } catch (throwable: Throwable) {
                issues += "Gun data $gunDataId: exclusive attachment $key skipped (${throwable.message})"
            }
        }
        return result
    }

    private fun parseGunData(id: ResourceLocation, jsonObject: JsonObject): TACZGunDataDefinition = TACZGunDataDefinition(
        raw = jsonObject,
        ammoId = jsonObject.resourceLocation("ammo"),
        // 缺省值与上游 GunData 一致（ammo_amount 30、rpm 300、aim_time 0.2）
        ammoAmount = jsonObject.intValue("ammo_amount", 30),
        extendedMagAmmoAmount = jsonObject.intArray("extended_mag_ammo_amount"),
        roundsPerMinute = jsonObject.intValue("rpm", 300),
        weight = jsonObject.floatValue("weight"),
        aimTime = jsonObject.floatValue("aim_time", 0.2f),
        allowAttachmentTypes = jsonObject.stringArray("allow_attachment_types"),
        exclusiveAttachments = parseExclusiveAttachments(id, jsonObject),
        builtinAttachments = parseBuiltinAttachments(id, jsonObject),
    )

    /** 单个槽位格式错误时只跳过该槽位并记录问题，不影响整把枪。 */
    private fun parseBuiltinAttachments(gunDataId: ResourceLocation, jsonObject: JsonObject): Map<String, TACZBuiltinAttachmentDefinition> {
        val builtin = jsonObject.getAsJsonObject("builtin_attachments") ?: return emptyMap()
        val result = LinkedHashMap<String, TACZBuiltinAttachmentDefinition>()
        builtin.entrySet().forEach { (slot, value) ->
            try {
                result[slot.lowercase(Locale.ROOT)] = TACZBuiltinAttachmentDefinition.parse(value)
            } catch (throwable: Throwable) {
                issues += "Gun data $gunDataId: builtin attachment for slot $slot skipped (${throwable.message})"
            }
        }
        return result
    }

    private fun parseBlockData(jsonObject: JsonObject): TACZBlockDataDefinition {
        val tabs = jsonObject.getAsJsonArray("tabs")
            ?.mapNotNull { element -> runCatching { TACZJson.GSON.fromJson(element, TACZWorkbenchTabDefinition::class.java) }.getOrNull() }
            ?: emptyList()
        return TACZBlockDataDefinition(
            raw = jsonObject,
            filter = jsonObject.resourceLocation("filter") ?: ResourceLocation(TACZLegacy.MOD_ID, "default"),
            tabs = tabs,
        )
    }

    private fun parseTagEntries(json: String): List<String> {
        val element = TACZJson.parseElement(json)
        if (!element.isJsonArray) {
            return emptyList()
        }
        return element.asJsonArray.mapNotNull { entry ->
            runCatching { entry.asString.trim() }.getOrNull()?.takeIf(String::isNotBlank)
        }
    }

    private fun mergeTagEntries(target: MutableMap<ResourceLocation, LinkedHashSet<String>>, id: ResourceLocation, values: List<String>): Unit {
        if (values.isEmpty()) {
            return
        }
        target.computeIfAbsent(id) { linkedSetOf() }.addAll(values)
    }
}

internal object TACZGunPackScanner {
    private val GUNPACK_INFO_PATTERN: Pattern = Pattern.compile("^assets/([a-z0-9_.-]+)/gunpack_info\\.json$", Pattern.CASE_INSENSITIVE)
    private val LANG_PATTERN: Pattern = Pattern.compile("^assets/([a-z0-9_.-]+)/lang/([\\w-]+)\\.(json|lang)$", Pattern.CASE_INSENSITIVE)

    internal fun scan(packsRoot: File): TACZRuntimeSnapshot {
        if (!packsRoot.exists()) {
            packsRoot.mkdirs()
        }
        val accumulator = TACZPackAccumulator()
        val entries = packsRoot.listFiles()?.sortedBy { it.name.lowercase(Locale.ROOT) }.orEmpty()
        entries.forEach { candidate -> scanCandidate(candidate, accumulator) }
        return accumulator.build()
    }

    private fun scanCandidate(candidate: File, accumulator: TACZPackAccumulator): Unit {
        if (!candidate.isDirectory && !(candidate.isFile && candidate.name.lowercase(Locale.ROOT).endsWith(".zip"))) {
            return
        }
        runCatching {
            when {
                candidate.isDirectory -> TACZDirectoryPackSource(candidate).use { source -> loadPack(source, candidate, accumulator) }
                else -> ZipFile(candidate).use { zipFile ->
                    TACZZipPackSource(candidate, zipFile).use { source -> loadPack(source, candidate, accumulator) }
                }
            }
        }.onFailure { throwable ->
            TACZLegacy.logger.warn("[GunPackRuntime] Skipping pack {} due to load failure.", candidate.name, throwable)
            accumulator.issues += "Pack ${candidate.name} skipped because it could not be read safely (${throwable.message ?: throwable.javaClass.simpleName})."
        }
    }

    private fun loadPack(source: TACZPackSource, candidate: File, accumulator: TACZPackAccumulator): Unit {
        val issues = accumulator.issues
        val packMetaText = source.readText("gunpack.meta.json") ?: return
        val meta = runCatching { TACZJson.fromJson(packMetaText, TACZPackMeta::class.java) }.getOrElse { throwable ->
            issues += "Failed to read gunpack meta from ${candidate.name}: ${throwable.message}"
            return
        }
        if (meta.name.isBlank()) {
            issues += "Pack ${candidate.name} has empty namespace in gunpack.meta.json."
            return
        }
        if (!TACZPackDependencyChecker.allMatch(meta.dependencies)) {
            issues += "Pack ${candidate.name} skipped because dependency version check failed."
            return
        }

        val packInfoByNamespace = LinkedHashMap<String, TACZPackInfo>()
        source.listEntries().forEach { entryName ->
            try {
                if (entryName == "gunpack.meta.json") {
                    return@forEach
                }
                val infoMatcher = GUNPACK_INFO_PATTERN.matcher(entryName)
                if (infoMatcher.matches()) {
                    val namespace = infoMatcher.group(1)
                    val info = TACZJson.fromJson(requireNotNull(source.readText(entryName)), TACZPackInfo::class.java)
                    packInfoByNamespace[namespace] = info
                    accumulator.packInfos[namespace] = info
                    return@forEach
                }
                val langMatcher = LANG_PATTERN.matcher(entryName)
                if (langMatcher.matches()) {
                    val locale = normalizeLocaleName(langMatcher.group(2))
                    val extension = langMatcher.group(3)
                    val translations = parseTranslations(requireNotNull(source.readText(entryName)), extension)
                    if (translations.isNotEmpty()) {
                        accumulator.translations.computeIfAbsent(locale) { LinkedHashMap() }.putAll(translations)
                    }
                    return@forEach
                }
                val (type, id) = TACZPackEntryType.match(entryName) ?: return@forEach
                val text = if (type == TACZPackEntryType.DATA_SCRIPT) {
                    source.readText(entryName) ?: return@forEach
                } else {
                    requireNotNull(source.readText(entryName))
                }
                accumulator.accept(type, id, text)
            } catch (throwable: Throwable) {
                issues += "Failed to parse ${candidate.name}:$entryName (${throwable.message ?: throwable.javaClass.simpleName})"
            }
        }

        accumulator.packs[candidate.name] = TACZLoadedPack(meta = meta, sourceFile = candidate, infoByNamespace = packInfoByNamespace)
    }

    private fun parseTranslations(json: String, extension: String): Map<String, String> {
        return if (extension.equals("json", ignoreCase = true)) {
            val objectNode = TACZJson.parseObject(json)
            val result = LinkedHashMap<String, String>()
            objectNode.entrySet().forEach { entry ->
                runCatching { entry.value.asString }.getOrNull()?.let { translated ->
                    result[entry.key] = translated
                }
            }
            result
        } else {
            parseLangFile(json)
        }
    }

    private fun parseLangFile(content: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        content.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                return@forEach
            }
            val separator = trimmed.indexOf('=')
            if (separator <= 0) {
                return@forEach
            }
            val key = trimmed.substring(0, separator).trim()
            val value = trimmed.substring(separator + 1).trim()
            if (key.isNotEmpty()) {
                result[key] = value
            }
        }
        return result
    }

    private fun normalizeLocaleName(value: String): String = value.lowercase(Locale.ROOT).replace('-', '_')
}

internal object TACZAttachmentModifierRegistry {
    private val readers: LinkedHashMap<String, TACZModifierReader<*>> = linkedMapOf(
        "ads" to TACZNumericModifierReader(id = "ads", optionalField = "ads_addend"),
        "ammo_speed" to TACZNumericModifierReader(id = "ammo_speed"),
        "armor_ignore" to TACZNumericModifierReader(id = "armor_ignore"),
        "damage" to TACZNumericModifierReader(id = "damage"),
        "effective_range" to TACZNumericModifierReader(id = "effective_range"),
        "explosion" to TACZRawJsonModifierReader(id = "explosion"),
        "head_shot" to TACZNumericModifierReader(id = "head_shot"),
        "ignite" to TACZIgniteModifierReader,
        "inaccuracy" to TACZInaccuracyModifierReader,
        "knockback" to TACZNumericModifierReader(id = "knockback"),
        "pierce" to TACZNumericModifierReader(id = "pierce"),
        "recoil" to TACZRecoilModifierReader,
        "rpm" to TACZNumericModifierReader(id = "rpm"),
        "silence" to TACZRawJsonModifierReader(id = "silence"),
        "weight_modifier" to TACZNumericModifierReader(id = "weight_modifier", optionalField = "weight"),
        "movement_speed" to TACZRawJsonModifierReader(id = "movement_speed"),
        "recoil_push" to TACZRawJsonModifierReader(id = "recoil_push"),
    )

    internal fun readModifiers(jsonObject: JsonObject): Map<String, JsonProperty<*>> {
        val result = LinkedHashMap<String, JsonProperty<*>>()
        readers.forEach { (id, reader) ->
            val property = reader.read(jsonObject) ?: return@forEach
            property.initComponents()
            result[id] = property
        }
        return result
    }

    internal fun evalNumeric(modifiers: List<Modifier>, defaultValue: Double): Double = ModifierEvaluator.eval(modifiers, defaultValue)

    internal fun evalRecoil(
        modifiers: List<TACZRecoilModifierValue>,
        defaultPitch: Float,
        defaultYaw: Float,
    ): ParameterizedCachePair<Float, Float> {
        val pitch = modifiers.map(TACZRecoilModifierValue::pitch)
        val yaw = modifiers.map(TACZRecoilModifierValue::yaw)
        return ParameterizedCachePair.of(pitch, yaw, defaultPitch, defaultYaw)
    }

    internal fun evalIgnite(modifiers: List<TACZIgniteValue>, defaultValue: TACZIgniteValue): TACZIgniteValue {
        val igniteEntity = ModifierEvaluator.eval(listOf(defaultValue.igniteEntity) + modifiers.map(TACZIgniteValue::igniteEntity), false)
        val igniteBlock = ModifierEvaluator.eval(listOf(defaultValue.igniteBlock) + modifiers.map(TACZIgniteValue::igniteBlock), false)
        return TACZIgniteValue(igniteEntity = igniteEntity, igniteBlock = igniteBlock)
    }

    internal fun evalInaccuracy(
        modifiers: List<Map<String, Modifier>>,
        defaults: Map<String, Float>,
    ): Map<String, Float> {
        val result = LinkedHashMap<String, Float>()
        defaults.forEach { (key, defaultValue) ->
            // 上游 InaccuracyModifier：inaccuracy 只作用于站立/移动；瞄准、潜行、趴下只认各自专门的字段
            val values = modifiers.mapNotNull { modifierMap ->
                when (key) {
                    "stand", "move" -> modifierMap["default"]
                    else -> modifierMap[key]
                }
            }
            result[key] = ModifierEvaluator.eval(values, defaultValue.toDouble()).toFloat()
        }
        return result
    }
}

private interface TACZModifierReader<T> {
    val id: String
    fun read(jsonObject: JsonObject): JsonProperty<T>?
}

private class TACZNumericModifierReader(
    override val id: String,
    private val optionalField: String? = null,
) : TACZModifierReader<Modifier> {
    override fun read(jsonObject: JsonObject): JsonProperty<Modifier>? {
        val modifier = when {
            jsonObject.has(id) -> TACZJson.GSON.fromJson(jsonObject.get(id), Modifier::class.java)
            !optionalField.isNullOrBlank() && jsonObject.has(optionalField) -> Modifier(addend = jsonObject.get(optionalField).asDouble)
            else -> null
        }
        return modifier?.let(::TACZSimpleJsonProperty)
    }
}

private object TACZRecoilModifierReader : TACZModifierReader<TACZRecoilModifierValue> {
    override val id: String = "recoil"

    override fun read(jsonObject: JsonObject): JsonProperty<TACZRecoilModifierValue>? {
        val newValue = jsonObject.getAsJsonObject("recoil")?.let { recoilObject ->
            TACZRecoilModifierValue(
                pitch = recoilObject.get("pitch")?.let { TACZJson.GSON.fromJson(it, Modifier::class.java) } ?: Modifier(),
                yaw = recoilObject.get("yaw")?.let { TACZJson.GSON.fromJson(it, Modifier::class.java) } ?: Modifier(),
            )
        }
        if (newValue != null) {
            return TACZSimpleJsonProperty(newValue)
        }
        val oldValue = jsonObject.getAsJsonObject("recoil_modifier")?.let { recoilObject ->
            TACZRecoilModifierValue(
                pitch = Modifier(percent = recoilObject.floatValue("pitch").toDouble()),
                yaw = Modifier(percent = recoilObject.floatValue("yaw").toDouble()),
            )
        }
        return oldValue?.let(::TACZSimpleJsonProperty)
    }
}

private object TACZIgniteModifierReader : TACZModifierReader<TACZIgniteValue> {
    override val id: String = "ignite"

    override fun read(jsonObject: JsonObject): JsonProperty<TACZIgniteValue>? {
        val element = jsonObject.get(id) ?: return null
        val value = when {
            element.isJsonPrimitive && element.asJsonPrimitive.isBoolean -> TACZIgniteValue(
                igniteEntity = element.asBoolean,
                igniteBlock = element.asBoolean,
            )
            else -> TACZJson.GSON.fromJson(element, TACZIgniteValue::class.java)
        }
        return TACZSimpleJsonProperty(value)
    }
}

private object TACZInaccuracyModifierReader : TACZModifierReader<Map<String, Modifier>> {
    override val id: String = "inaccuracy"

    override fun read(jsonObject: JsonObject): JsonProperty<Map<String, Modifier>>? {
        val defaultModifier = when {
            jsonObject.has("inaccuracy") -> TACZJson.GSON.fromJson(jsonObject.get("inaccuracy"), Modifier::class.java)
            jsonObject.has("inaccuracy_addend") -> Modifier(addend = jsonObject.get("inaccuracy_addend").asDouble)
            else -> null
        }
        val map = LinkedHashMap<String, Modifier>()
        if (defaultModifier != null) {
            map["default"] = defaultModifier
        }
        jsonObject.get("aim_inaccuracy")?.let { map["aim"] = TACZJson.GSON.fromJson(it, Modifier::class.java) }
        jsonObject.get("sneak_inaccuracy")?.let { map["sneak"] = TACZJson.GSON.fromJson(it, Modifier::class.java) }
        jsonObject.get("lie_inaccuracy")?.let { map["lie"] = TACZJson.GSON.fromJson(it, Modifier::class.java) }
        return if (map.isEmpty()) null else TACZSimpleJsonProperty(map)
    }
}

private class TACZRawJsonModifierReader(
    override val id: String,
) : TACZModifierReader<JsonElement> {
    override fun read(jsonObject: JsonObject): JsonProperty<JsonElement>? =
        jsonObject.get(id)?.let(::TACZSimpleJsonProperty)
}

private class TACZSimpleJsonProperty<T>(value: T) : JsonProperty<T>(value) {
    override fun initComponents(): Unit = Unit
}

private object TACZPackDependencyChecker {
    private val versionCache: MutableMap<String, ModContainer?> = ConcurrentHashMap()

    fun allMatch(dependencies: Map<String, String>): Boolean {
        if (dependencies.isEmpty()) {
            return true
        }
        return dependencies.entries.all { (modId, versionRange) -> versionMatch(modId, versionRange) }
    }

    private fun versionMatch(modId: String, version: String): Boolean {
        val container = runCatching {
            versionCache.computeIfAbsent(modId) { Loader.instance().indexedModList[modId] }
        }.getOrNull() ?: return false
        val currentVersion = container.processedVersion
        return runCatching {
            val expected = VersionParser.parseVersionReference("$modId@$version")
            VersionParser.satisfies(expected, currentVersion)
        }.getOrDefault(false)
    }
}

private interface TACZPackSource : AutoCloseable {
    fun listEntries(): Sequence<String>
    fun readText(path: String): String?
    override fun close(): Unit = Unit
}

private class TACZDirectoryPackSource(private val root: File) : TACZPackSource {
    override fun listEntries(): Sequence<String> {
        if (!root.isDirectory) {
            return emptySequence()
        }
        val rootPath = root.toPath()
        val entries = mutableListOf<String>()
        Files.walk(rootPath).use { stream ->
            stream
                .filter(Files::isRegularFile)
                .forEach { path ->
                    entries += rootPath.relativize(path).toString().replace(File.separatorChar, '/')
                }
        }
        entries.sort()
        return entries.asSequence()
    }

    override fun readText(path: String): String? {
        val file = root.toPath().resolve(path)
        if (!Files.isRegularFile(file)) {
            return null
        }
        return Files.newBufferedReader(file, StandardCharsets.UTF_8).use { it.readText() }
    }
}

private class TACZZipPackSource(
    private val file: File,
    private val zipFile: ZipFile,
) : TACZPackSource {
    override fun listEntries(): Sequence<String> = try {
        Collections.list(zipFile.entries()).map { it.name }.sorted().asSequence()
    } catch (exception: IllegalArgumentException) {
        throw IllegalStateException("Failed to enumerate zip entries for ${file.name}", exception)
    }

    override fun readText(path: String): String? {
        try {
            val entry = zipFile.getEntry(path) ?: return null
            return zipFile.getInputStream(entry).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        } catch (exception: IllegalArgumentException) {
            throw IllegalStateException("Failed to read zip entry $path from ${file.name}", exception)
        }
    }
}

internal object TACZJson {
    private val resourceLocationSerializer: JsonSerializer<ResourceLocation> = JsonSerializer { src, _, _ ->
        com.google.gson.JsonPrimitive(src.toString())
    }
    private val resourceLocationDeserializer: JsonDeserializer<ResourceLocation> = JsonDeserializer { json, _, _ ->
        ResourceLocation(json.asString)
    }

    val GSON: Gson = GsonBuilder()
        .registerTypeAdapter(ResourceLocation::class.java, resourceLocationSerializer)
        .registerTypeAdapter(ResourceLocation::class.java, resourceLocationDeserializer)
        .create()

    fun parseObject(json: String): JsonObject = parseElement(json).asJsonObject

    fun parseElement(json: String): JsonElement {
        val reader = JsonReader(StringReader(json))
        reader.isLenient = true
        return JsonParser().parse(reader)
    }

    /** 读取索引与数据文件用的对象，值为 null 的字段当作没有写 */
    fun parseDefinition(json: String): JsonObject = withoutNulls(parseElement(json)).asJsonObject

    fun <T : Any> fromJson(json: String, clazz: Class<T>): T =
        requireNotNull(GSON.fromJson(withoutNulls(parseElement(json)), clazz)) { "the file is empty" }

    /** 去掉值为 null 的字段与数组元素：对 Gson 来说写了 null 的字段会盖掉默认值，文件为空时则整个结果都是 null */
    private fun withoutNulls(element: JsonElement): JsonElement {
        when (element) {
            is JsonObject -> element.entrySet().apply { removeIf { it.value.isJsonNull } }.forEach { withoutNulls(it.value) }
            is JsonArray -> {
                val values = element.iterator()
                while (values.hasNext()) {
                    val value = values.next()
                    if (value.isJsonNull) values.remove() else withoutNulls(value)
                }
            }
        }
        return element
    }
}

private fun JsonObject.resourceLocation(key: String): ResourceLocation? =
    get(key)?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }?.let(::ResourceLocation)

private fun JsonObject.intValue(key: String, defaultValue: Int = 0): Int = get(key)?.takeIf { !it.isJsonNull }?.asInt ?: defaultValue

private fun JsonObject.floatValue(key: String, defaultValue: Float = 0.0f): Float = get(key)?.takeIf { !it.isJsonNull }?.asFloat ?: defaultValue

private fun JsonObject.intArray(key: String): IntArray? =
    getAsJsonArray(key)?.map { it.asInt }?.toIntArray()

private fun JsonObject.stringArray(key: String): List<String> =
    getAsJsonArray(key)?.map { it.asString } ?: emptyList()

private fun JsonObject.getAsJsonObject(key: String): JsonObject? =
    get(key)?.takeIf { it.isJsonObject }?.asJsonObject

private const val ALLOW_ATTACHMENT_PREFIX: String = "allow_attachments/"
private const val ATTACHMENT_TAG_ROOT_PREFIX: String = "attachments/"
