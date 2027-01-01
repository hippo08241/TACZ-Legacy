package com.tacz.legacy.addon.npc

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityList
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.EnumCreatureType
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.inventory.EntityEquipmentSlot
import net.minecraft.util.ResourceLocation
import java.io.File

/** NPC 的外观。[texture] 是完整的资源路径，格式与玩家皮肤相同 */
internal class NpcSkin(val texture: String, val slim: Boolean)

/** 一种 NPC：属于谁、攻击谁、带什么装备（上游 NPCTemplate） */
internal class NpcLoadout(
    val aligned: Set<String> = emptySet(),
    val opposed: Set<String> = emptySet(),
    val names: List<String> = emptyList(),
    val equipment: NpcEquipment? = null,
    /** 单独指定的装备：槽位 → 物品写法（见 [NpcItems]） */
    val items: Map<EntityEquipmentSlot, String> = emptyMap(),
    val skins: List<NpcSkin> = listOf(DEFAULT_SKIN),
) {
    companion object {
        val DEFAULT_SKIN: NpcSkin = NpcSkin("textures/entity/steve.png", false)
    }
}

/** 从战利品表生成的全套装备，与各槽位被打倒后的掉落几率 */
internal class NpcEquipment(val table: ResourceLocation, val dropChances: Map<EntityEquipmentSlot, Float>) {
    fun dropChance(slot: EntityEquipmentSlot): Float = dropChances[slot] ?: 0f

    companion object {
        const val DEFAULT_DROP_CHANCE: Float = 0.1f
    }
}

/** 在 [structure] 里生成的 [entities] 有 [chance] 的几率换成 NPC */
internal class NpcReplacement(val structure: String, val entities: Set<ResourceLocation>, val loadout: String, val chance: Float)

/**
 * config/tacz/npcs 里的三个文件，格式与上游的 tacznpc_loadouts.json、tacznpc_factions.json、tacznpc_structures.json 相同，
 * 可以直接把 1.20.1 的文件拿来用：生物和结构的新名字会换成 1.12 的，1.12 没有的忽略。
 */
internal object NpcData {
    const val DEFAULT: String = "default"
    private const val DIRECTORY: String = "npcs"
    private val PLAYER: ResourceLocation = ResourceLocation("minecraft", "player")

    /** 1.13 之后改了名字的生物 */
    private val RENAMED_ENTITIES: Map<String, String> = mapOf(
        "iron_golem" to "villager_golem",
        "snow_golem" to "snowman",
        "evoker" to "evocation_illager",
        "vindicator" to "vindication_illager",
        "illusioner" to "illusion_illager",
        "zombified_piglin" to "zombie_pigman",
    )

    /** 类别名 → 1.12 的生物类别；新版的其他类别（UNDERGROUND_WATER_CREATURE 等）在 1.12 里都是水生生物 */
    private val CATEGORIES: Map<String, EnumCreatureType> = mapOf(
        "monster" to EnumCreatureType.MONSTER,
        "creature" to EnumCreatureType.CREATURE,
        "ambient" to EnumCreatureType.AMBIENT,
        "water_creature" to EnumCreatureType.WATER_CREATURE,
        "water_ambient" to EnumCreatureType.WATER_CREATURE,
        "underground_water_creature" to EnumCreatureType.WATER_CREATURE,
        "axolotls" to EnumCreatureType.WATER_CREATURE,
    )
    private const val MISC: String = "misc"

    @Volatile
    private var loadouts: Map<String, NpcLoadout> = emptyMap()

    @Volatile
    private var factions: Map<String, Set<ResourceLocation>> = emptyMap()

    @Volatile
    var replacements: List<NpcReplacement> = emptyList()
        private set

    val loadoutNames: Set<String>
        get() = loadouts.keys

    /** 没有这个名字时用 default */
    fun loadout(name: String): NpcLoadout = loadouts[name] ?: loadouts[DEFAULT] ?: NpcLoadout()

    /** 没有文件时先写出默认内容。某个文件有错误时用它的默认内容，并记录原因 */
    fun reload() {
        val directory = LegacyConfigManager.getModConfigDirectory()?.let { File(it, DIRECTORY) } ?: return
        loadouts = read(directory, "loadouts.json", ::parseLoadouts)
        factions = read(directory, "factions.json", ::parseFactions)
        replacements = read(directory, "structures.json", ::parseReplacements)
    }

    private fun <T> read(directory: File, name: String, parse: (JsonObject) -> T): T {
        val default = javaClass.getResource("/assets/tacznpcs/defaults/$name")!!.readText()
        val file = File(directory, name)
        try {
            if (!file.isFile || file.length() == 0L) {
                directory.mkdirs()
                file.writeText(default)
            }
            return parse(JsonParser().parse(file.readText()).asJsonObject)
        } catch (exception: Exception) {
            TACZLegacy.logger.error("Could not read {}, using the default values", file, exception)
            return parse(JsonParser().parse(default).asJsonObject)
        }
    }

    internal fun parseLoadouts(root: JsonObject): Map<String, NpcLoadout> = root.entrySet().associate { (name, value) ->
        val obj = value.asJsonObject
        fun strings(key: String): List<String> = obj.get(key)?.asJsonArray?.map(JsonElement::getAsString).orEmpty()
        name to NpcLoadout(
            aligned = strings("aligned").toSet(),
            opposed = strings("opposed").toSet(),
            names = strings("names"),
            equipment = obj.get("equipment")?.asJsonObject?.let(::parseEquipment),
            items = ITEM_KEYS.mapNotNull { (key, slot) -> obj.get(key)?.let { slot to it.asString } }.toMap(),
            skins = when (val skin = obj.get("skin")) {
                null -> emptyList()
                else -> (if (skin.isJsonArray) skin.asJsonArray.toList() else listOf(skin)).map(JsonElement::getAsJsonObject).map {
                    NpcSkin(it.get("id").asString, it.get("slim")?.asBoolean ?: false)
                }
            }.ifEmpty { listOf(NpcLoadout.DEFAULT_SKIN) },
        )
    }

    private val ITEM_KEYS: Map<String, EntityEquipmentSlot> = mapOf(
        "helmet" to EntityEquipmentSlot.HEAD,
        "chestplate" to EntityEquipmentSlot.CHEST,
        "leggings" to EntityEquipmentSlot.LEGS,
        "boots" to EntityEquipmentSlot.FEET,
        "primary" to EntityEquipmentSlot.MAINHAND,
        "secondary" to EntityEquipmentSlot.OFFHAND,
    )

    private fun parseEquipment(obj: JsonObject): NpcEquipment {
        val chances = obj.get("dropChances")?.asJsonObject
        return NpcEquipment(
            table = ResourceLocation(obj.get("table")?.asString ?: "minecraft:empty"),
            dropChances = EntityEquipmentSlot.values().associateWith { slot ->
                if (chances == null) NpcEquipment.DEFAULT_DROP_CHANCE else chances.entrySet().firstOrNull { it.key.equals(slot.getName(), ignoreCase = true) }?.value?.asFloat ?: 0f
            },
        )
    }

    internal fun parseFactions(root: JsonObject): Map<String, Set<ResourceLocation>> =
        root.entrySet().associate { (name, value) -> name to value.asJsonArray.map { entityId(it.asString) }.toSet() }

    internal fun parseReplacements(root: JsonObject): List<NpcReplacement> = root.entrySet().flatMap { (key, value) ->
        val structure = structureName(key) ?: return@flatMap emptyList()
        value.asJsonArray.map(JsonElement::getAsJsonObject).map { entry ->
            NpcReplacement(
                structure = structure,
                entities = entry.get("entities").asJsonArray.map { entityId(it.asString) }.toSet(),
                loadout = entry.get("loadout").asString,
                chance = entry.get("chance").asFloat,
            )
        }
    }.distinctBy { listOf(it.structure, it.entities, it.loadout) }

    private fun entityId(name: String): ResourceLocation = ResourceLocation(name).let { id ->
        RENAMED_ENTITIES[id.path]?.takeIf { id.namespace == "minecraft" }?.let { ResourceLocation("minecraft", it) } ?: id
    }

    /** 新版把村庄按生物群系分成几种，1.12 只有一种；1.12 没有的结构为 null。其他名字按 1.12 的结构名处理 */
    private fun structureName(name: String): String? = when (val path = name.removePrefix("minecraft:").lowercase()) {
        "mansion" -> "Mansion"
        "pillager_outpost" -> null
        else -> if (path.startsWith("village")) "Village" else name
    }

    /** [entity] 是否属于 [group]：生物类别，或 factions.json 里的一方 */
    fun isMember(entity: Entity, group: String): Boolean {
        val category = group.lowercase()
        CATEGORIES[category]?.let { if (entity.isCreatureType(it, false)) return true }
        if (category == MISC && entity is EntityLivingBase && entity !is EntityGunnerNpc && CATEGORIES.values.none { entity.isCreatureType(it, false) }) {
            return true
        }
        val members = factions[group] ?: return false
        return (if (entity is EntityPlayer) PLAYER else EntityList.getKey(entity)) in members
    }
}
