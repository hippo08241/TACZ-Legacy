package com.tacz.legacy.common.resource

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonPrimitive
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.application.gunsmith.ModernMaterials
import net.minecraft.util.ResourceLocation
import net.minecraft.world.storage.loot.LootContext
import net.minecraft.world.storage.loot.LootEntry
import net.minecraft.world.storage.loot.LootPool
import net.minecraft.world.storage.loot.LootTable
import net.minecraft.world.storage.loot.LootTableManager
import net.minecraft.world.storage.loot.RandomValueRange
import net.minecraft.world.storage.loot.conditions.LootCondition
import net.minecraft.world.storage.loot.conditions.LootConditionManager
import net.minecraft.world.storage.loot.functions.LootFunction
import net.minecraft.world.storage.loot.functions.LootFunctionManager
import net.minecraftforge.common.ForgeHooks
import net.minecraftforge.event.LootTableLoadEvent
import net.minecraftforge.fml.common.FMLCommonHandler
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/** 枪包 `tacz_loot_injectors` 下的一个文件：向 [lootTables] 追加 [definition] 里的奖池 */
internal data class TACZLootInjectionDefinition(
    val id: ResourceLocation,
    val lootTables: List<ResourceLocation>,
    val definition: JsonObject,
) {
    internal companion object {
        fun parse(id: ResourceLocation, json: JsonObject): TACZLootInjectionDefinition {
            val tables = json.getAsJsonArray("loot_tables")?.map(JsonElement::getAsString)
                ?: json.get("loot_table")?.let { listOf(it.asString) }
                ?: throw JsonParseException("Loot injection $id must define loot_table or loot_tables")
            if (!json.has("pools")) {
                throw JsonParseException("Loot injection $id must define pools")
            }
            return TACZLootInjectionDefinition(id, tables.map(::ResourceLocation), json)
        }
    }
}

/**
 * 枪包向战利品表追加掉落（上游 LootInjectionManager 与 LootTableInjectorModifier）。
 * 1.12 没有全局战利品修改器，改为在战利品表加载时追加奖池；`/tacz reload` 后重新加载战利品表。
 */
internal object GunPackLootInjections {
    /** 与 LootTableManager 的 Gson 相同（那个是私有的） */
    private val GSON = GsonBuilder()
        .registerTypeAdapter(RandomValueRange::class.java, RandomValueRange.Serializer())
        .registerTypeAdapter(LootPool::class.java, LootPool.Serializer())
        .registerTypeAdapter(LootTable::class.java, LootTable.Serializer())
        .registerTypeHierarchyAdapter(LootEntry::class.java, LootEntry.Serializer())
        .registerTypeHierarchyAdapter(LootFunction::class.java, LootFunctionManager.Serializer())
        .registerTypeHierarchyAdapter(LootCondition::class.java, LootConditionManager.Serializer())
        .registerTypeHierarchyAdapter(LootContext.EntityTarget::class.java, LootContext.EntityTarget.Serializer())
        .create()

    /** 已加载的战利品表里是否有枪包的奖池；重载后即使新枪包没有注入，也要把旧的去掉 */
    private var injected = false

    @SubscribeEvent
    fun onLootTableLoad(event: LootTableLoadEvent) {
        TACZGunPackRuntimeRegistry.getSnapshot().lootInjections
            .filter { event.name in it.lootTables }
            .forEachIndexed { index, injection -> inject(event.table, "${injection.id}/$index", injection, event.lootTableManager) }
    }

    private fun inject(table: LootTable, poolName: String, injection: TACZLootInjectionDefinition, manager: LootTableManager) {
        try {
            val pools = legacyPools(injection.definition.getAsJsonArray("pools"), poolName)
            val source = JsonObject().apply { add("pools", pools) }
            // custom = true：不触发加载事件，也不要求每个条目都有名字
            val parsed = ForgeHooks.loadLootTable(GSON, injection.id, source.toString(), true, manager) ?: return
            pools.forEach { pool -> parsed.getPool(pool.asJsonObject.get("name").asString)?.let(table::addPool) }
            injected = true
        } catch (e: RuntimeException) {
            TACZLegacy.logger.warn("Failed to apply loot injection {}: {}", injection.id, e.message)
        }
    }

    /** 枪包重载后调用（服务器线程） */
    fun onPacksReloaded() {
        if (injected || TACZGunPackRuntimeRegistry.getSnapshot().lootInjections.isNotEmpty()) {
            injected = false
            FMLCommonHandler.instance().minecraftServerInstance?.getWorld(0)?.lootTableManager?.reloadLootTables()
        }
    }

    // ---------------- 新版战利品 JSON → 1.12 ----------------

    internal fun legacyPools(pools: JsonArray, namePrefix: String): JsonArray = JsonArray().apply {
        pools.forEachIndexed { index, pool ->
            add((legacyValue(pool) as JsonObject).apply { addProperty("name", "$namePrefix#$index") })
        }
    }

    private fun legacyValue(element: JsonElement): JsonElement = when {
        element.isJsonArray -> JsonArray().apply { element.asJsonArray.forEach { add(legacyValue(it)) } }
        element.isJsonObject -> legacyObject(element.asJsonObject)
        else -> element
    }

    private fun legacyObject(source: JsonObject): JsonElement {
        val type = source.get("type")?.takeIf(JsonElement::isJsonPrimitive)?.asString?.removePrefix("minecraft:")
        if (type == "constant" && source.has("value")) {
            return source.get("value")
        }
        val result = JsonObject()
        source.entrySet().forEach { (key, value) -> result.add(key, legacyValue(value)) }
        if (type != null) {
            // 条目类型在 1.12 不带命名空间；数值范围的 type 会被忽略
            result.addProperty("type", type)
        }
        if (type == "item") {
            replaceMissingItem(result)
        }
        return result
    }

    /** 1.12 没有的原版物品：与制作材料用同样的替代规则 */
    private fun replaceMissingItem(entry: JsonObject) {
        val name = entry.get("name")?.asString ?: return
        val substitute = ModernMaterials.forMissingItem(ResourceLocation(name)).firstOrNull() ?: return
        entry.addProperty("name", substitute.item.registryName.toString())
        if (substitute.metadata != 0) {
            val functions = JsonArray()
            functions.add(JsonObject().apply { addProperty("function", "minecraft:set_data"); add("data", JsonPrimitive(substitute.metadata)) })
            entry.getAsJsonArray("functions")?.let(functions::addAll)
            entry.add("functions", functions)
        }
    }
}
