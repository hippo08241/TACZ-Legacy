package com.tacz.legacy.addon.tweaks.bullet

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import net.minecraft.util.JsonUtils

// 规则文件的格式与 TaCZ Tweaks 2.15.0（GPLv3）相同；写错的值直接报错，和上游一样整个文件不生效。

internal fun JsonObject.float(name: String, default: Float): Float = JsonUtils.getFloat(this, name, default)

internal fun JsonObject.int(name: String, default: Int): Int = JsonUtils.getInt(this, name, default)

internal fun JsonObject.bool(name: String, default: Boolean): Boolean = JsonUtils.getBoolean(this, name, default)

internal fun JsonObject.string(name: String): String = JsonUtils.getString(this, name)

internal fun JsonObject.obj(name: String): JsonObject? = if (has(name)) JsonUtils.getJsonObject(this, name) else null

internal fun JsonElement.asObject(name: String): JsonObject = JsonUtils.getJsonObject(this, name)

internal fun JsonElement.asText(name: String): String = JsonUtils.getString(this, name)

/** 数组；没有写时为空 */
internal fun JsonObject.list(name: String): List<JsonElement> = if (has(name)) JsonUtils.getJsonArray(this, name).toList() else emptyList()

/** 一个值，或值的数组；没有写时为空 */
internal fun JsonObject.oneOrMore(name: String): List<JsonElement> {
    val value = get(name) ?: return emptyList()
    return if (value.isJsonArray) value.asJsonArray.toList() else listOf(value)
}

internal fun unknown(kind: String, value: String): Nothing = throw JsonParseException("Unknown $kind '$value'")

/** 列表为空时总是成立 */
internal inline fun <T> Collection<T>.anyOrEmpty(predicate: (T) -> Boolean): Boolean = isEmpty() || any(predicate)

/** 两端都包含；没有写的一端不限制 */
internal class ValueRange(private val min: Double, private val max: Double) {
    operator fun contains(value: Double): Boolean = value in min..max

    internal companion object {
        val ANY: ValueRange = ValueRange(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)

        fun parse(json: JsonObject): ValueRange = ValueRange(
            if (json.has("min")) JsonUtils.getFloat(json, "min").toDouble() else ANY.min,
            if (json.has("max")) JsonUtils.getFloat(json, "max").toDouble() else ANY.max,
        )

        /** 一个数，或 min 与 max（1.20.1 的 MinMaxBounds） */
        fun parseBounds(json: JsonElement, name: String): ValueRange =
            if (json.isJsonPrimitive) JsonUtils.getInt(json, name).toDouble().let { ValueRange(it, it) } else parse(json.asObject(name))
    }
}
