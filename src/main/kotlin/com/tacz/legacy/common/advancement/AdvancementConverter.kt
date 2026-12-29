package com.tacz.legacy.common.advancement

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.tacz.legacy.common.application.gunsmith.ModernMaterials
import net.minecraft.entity.EntityList
import net.minecraft.nbt.JsonToNBT
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.registry.ForgeRegistries

/** 1.12 表示不了的进度（用到了没有的生物、物品或条件）：整条跳过，不能放宽条件变成随便就能完成 */
internal class UnsupportedAdvancementException(message: String) : RuntimeException(message)

/**
 * 把枪包 `data/<命名空间>/advancements` 里的新版进度 JSON 改成 1.12 能读的格式。
 * 1.12 没有的条件换成 [TACZCriteria] 里的同类条件；不认识的条件或字段一律报 [UnsupportedAdvancementException]。
 */
internal class AdvancementConverter(
    private val itemExists: (ResourceLocation) -> Boolean = { ForgeRegistries.ITEMS.containsKey(it) },
    private val entityExists: (ResourceLocation) -> Boolean = EntityList::isRegistered,
    /** 模组语言文件里没有的翻译键：返回枪包自带的译文 */
    private val packText: (String) -> String? = { null },
) {
    internal fun convert(source: JsonObject): JsonObject = JsonObject().apply {
        for (key in listOf("parent", "requirements", "rewards")) {
            source.get(key)?.let { add(key, it) }
        }
        source.getAsJsonObject("display")?.let { add("display", display(it)) }
        val criteria = source.getAsJsonObject("criteria") ?: throw JsonParseException("Missing criteria")
        add("criteria", JsonObject().apply { criteria.entrySet().forEach { (name, value) -> add(name, criterion(value.asJsonObject)) } })
    }

    // ---------------- 显示 ----------------

    private fun display(source: JsonObject): JsonObject = JsonObject().apply {
        source.entrySet().forEach { (key, value) ->
            add(key, when (key) {
                "icon" -> icon(value.asJsonObject)
                "title", "description" -> text(value)
                else -> value
            })
        }
    }

    private fun text(source: JsonElement): JsonElement {
        val key = (source as? JsonObject)?.get("translate")?.asString ?: return source
        val text = packText(key) ?: return source
        return JsonObject().apply { addProperty("text", text) }
    }

    private fun icon(source: JsonObject): JsonObject {
        val id = ResourceLocation(source.get("item").asString)
        val result = JsonObject()
        val substitute = ModernMaterials.forMissingItem(id).firstOrNull()
        when {
            substitute != null -> {
                result.addProperty("item", substitute.item.registryName.toString())
                result.addProperty("data", substitute.metadata)
            }
            itemExists(id) -> {
                result.addProperty("item", id.toString())
                source.get("nbt")?.let { result.addProperty("nbt", itemNbt(id, it.asString)) }
            }
            else -> throw UnsupportedAdvancementException("no item $id for the icon")
        }
        return result
    }

    /** 弹药盒的等级在本模组里存为 AmmoLevel */
    private fun itemNbt(id: ResourceLocation, nbt: String): String {
        if (id != AMMO_BOX) {
            return nbt
        }
        val tag = JsonToNBT.getTagFromJson(nbt)
        if (tag.hasKey("Level")) {
            tag.setInteger("AmmoLevel", tag.getInteger("Level"))
            tag.removeTag("Level")
        }
        return tag.toString()
    }

    // ---------------- 条件 ----------------

    private fun criterion(source: JsonObject): JsonObject {
        val trigger = ResourceLocation(source.get("trigger").asString)
        val conditions = source.getAsJsonObject("conditions") ?: JsonObject()
        val (legacyTrigger, legacyConditions) = when (trigger.toString()) {
            "minecraft:location", "minecraft:tick", "minecraft:impossible", "tacz:gun_refit" ->
                trigger to conditions.also { it.requireOnly("$trigger") }
            "tacz:target_hit" -> trigger to conditions.also { it.requireOnly("$trigger", "distance") }
            "minecraft:inventory_changed" -> {
                conditions.requireOnly("$trigger", "items")
                trigger to JsonObject().apply { conditions.getAsJsonArray("items")?.let { add("items", itemPredicates(it)) } }
            }
            "minecraft:recipe_crafted" -> {
                conditions.requireOnly("$trigger", "recipe_id", "ingredients")
                TACZCriteria.RECIPE_CRAFTED.id to JsonObject().apply {
                    add("recipe_id", conditions.get("recipe_id"))
                    conditions.getAsJsonArray("ingredients")?.let { add("ingredients", itemPredicates(it)) }
                }
            }
            "minecraft:item_used_on_block" -> {
                conditions.requireOnly("$trigger", "location", "item")
                TACZCriteria.ITEM_USED_ON_BLOCK.id to JsonObject().apply {
                    add("blocks", blocks(conditions.getAsJsonArray("location")))
                    conditions.get("item")?.let { add("item", itemPredicate(it.asJsonObject)) }
                }
            }
            "minecraft:player_killed_entity" -> {
                conditions.requireOnly("$trigger", "player", "entity")
                TACZCriteria.PLAYER_KILLED_ENTITY.id to JsonObject().apply {
                    for (key in listOf("player", "entity")) {
                        conditions.get(key)?.let { add(key, entityCondition(it)) }
                    }
                }
            }
            else -> throw UnsupportedAdvancementException("trigger $trigger")
        }
        return JsonObject().apply {
            addProperty("trigger", legacyTrigger.toString())
            add("conditions", legacyConditions)
        }
    }

    private fun itemPredicates(source: JsonArray): JsonArray = JsonArray().apply { source.forEach { add(itemPredicate(it.asJsonObject)) } }

    /** 新版的一个物品条件可以列出多个物品，1.12 只能写一个，改用自定义的 [TACZCriteria.ITEMS_PREDICATE] */
    private fun itemPredicate(source: JsonObject): JsonObject {
        source.requireOnly("item predicate", "items", "nbt", "count")
        val result = JsonObject()
        source.entrySet().forEach { (key, value) -> result.add(key, value) }
        result.addProperty("type", TACZCriteria.ITEMS_PREDICATE.toString())
        source.getAsJsonArray("items")?.let { items ->
            if (items.none { itemExists(ResourceLocation(it.asString)) }) {
                throw UnsupportedAdvancementException("none of the items $items exists")
            }
        }
        return result
    }

    /** 只支持“点击的方块是其中之一” */
    private fun blocks(location: JsonArray?): JsonArray {
        val check = location?.singleOrNull() as? JsonObject ?: throw UnsupportedAdvancementException("location condition $location")
        check.requireOnly("location condition", "condition", "predicate")
        if (check.get("condition").asString.removePrefix("minecraft:") != "location_check") {
            throw UnsupportedAdvancementException("location condition ${check.get("condition")}")
        }
        val predicate = check.getAsJsonObject("predicate").also { it.requireOnly("location predicate", "block") }
        return predicate.getAsJsonObject("block").also { it.requireOnly("block predicate", "blocks") }.getAsJsonArray("blocks")
    }

    private fun entityCondition(source: JsonElement): JsonObject {
        // 新版也可以写成战利品条件的数组
        val entity = source as? JsonObject ?: throw UnsupportedAdvancementException("entity condition list")
        entity.requireOnly("entity condition", "type", "distance", "nbt", "equipment")
        entity.get("type")?.asString?.let { type ->
            if (type.startsWith("#") || !entityExists(ResourceLocation(type))) {
                throw UnsupportedAdvancementException("no entity $type")
            }
        }
        return JsonObject().apply {
            entity.entrySet().forEach { (key, value) ->
                add(key, if (key != "equipment") value else JsonObject().apply {
                    value.asJsonObject.entrySet().forEach { (slot, item) -> add(slot, itemPredicate(item.asJsonObject)) }
                })
            }
        }
    }

    private fun JsonObject.requireOnly(owner: String, vararg supported: String) {
        entrySet().firstOrNull { it.key !in supported }?.let { throw UnsupportedAdvancementException("$owner: ${it.key}") }
    }

    private companion object {
        val AMMO_BOX = ResourceLocation("tacz", "ammo_box")
    }
}
