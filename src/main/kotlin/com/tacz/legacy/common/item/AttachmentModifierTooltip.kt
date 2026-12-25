package com.tacz.legacy.common.item

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.tacz.legacy.api.modifier.JsonProperty
import com.tacz.legacy.api.modifier.Modifier
import com.tacz.legacy.api.modifier.ModifierEvaluator
import com.tacz.legacy.common.resource.TACZIgniteValue
import com.tacz.legacy.common.resource.TACZJson
import com.tacz.legacy.common.resource.TACZRecoilModifierValue
import net.minecraft.util.text.TextFormatting

/**
 * 配件属性修改的提示文本，规则与上游各 IAttachmentModifier 的 initComponents 一致：
 * 用一个固定的基准值试算，比较结果相对基准变大还是变小，只给出“提升/降低”而不给具体数值。
 */
internal object AttachmentModifierTooltip {
    internal data class Line(val color: TextFormatting, val key: String)

    /** 上游 AttachmentPropertyManager 的注册顺序（recoil_push 是 1.2.0 的功能，这里没有对应数据）。 */
    private val UPSTREAM_REGISTER_ORDER: List<String> = listOf(
        "ads", "ammo_speed", "armor_ignore", "damage", "effective_range", "explosion", "head_shot",
        "ignite", "inaccuracy", "knockback", "pierce", "recoil_push", "recoil", "rpm", "silence",
        "weight_modifier", "movement_speed",
    )

    internal fun lines(modifiers: Map<String, JsonProperty<*>>, defaultFireSoundDistance: Int): List<Line> {
        // 上游 AttachmentData 用 HashMap 存放属性，提示按它的遍历顺序输出；
        // 按同样的顺序插入同样的键，java.util.HashMap 的遍历顺序也就相同
        val ordered = HashMap<String, JsonProperty<*>>()
        UPSTREAM_REGISTER_ORDER.forEach { id -> modifiers[id]?.let { ordered[id] = it } }
        val result = mutableListOf<Line>()
        ordered.forEach { (id, property) -> appendLines(id, property.getValue(), defaultFireSoundDistance, result) }
        return result
    }

    private fun appendLines(id: String, value: Any?, defaultFireSoundDistance: Int, out: MutableList<Line>) {
        when (id) {
            // 瞄准时间、重量：变大是坏事
            "ads" -> worseWhenLarger(value as? Modifier, 0.2, "ads", out)
            "weight_modifier" -> worseWhenLarger(value as? Modifier, 0.2, "weight", out)
            "ammo_speed" -> betterWhenLarger(value as? Modifier, 300.0, "ammo_speed", out)
            "armor_ignore" -> betterWhenLarger(value as? Modifier, 0.5, "armor_ignore", out)
            "damage" -> betterWhenLarger(value as? Modifier, 9.0, "damage", out)
            "effective_range" -> betterWhenLarger(value as? Modifier, 25.0, "effective_range", out)
            "head_shot" -> betterWhenLarger(value as? Modifier, 2.0, "head_shot", out)
            "knockback" -> betterWhenLarger(value as? Modifier, 0.2, "knockback", out)
            "pierce" -> (value as? Modifier)?.let { modifier ->
                val pierce = Math.round(ModifierEvaluator.eval(modifier, 5.0)).coerceAtLeast(1L)
                compare(pierce.compareTo(5L), "pierce", larger = TextFormatting.GREEN, out = out)
            }
            "rpm" -> (value as? Modifier)?.let { modifier ->
                val rpm = Math.round(ModifierEvaluator.eval(modifier, 300.0)).toInt()
                compare(rpm.compareTo(300), "rpm", larger = TextFormatting.GREEN, out = out)
            }
            "recoil" -> (value as? TACZRecoilModifierValue)?.let { recoil ->
                val pitch = ModifierEvaluator.eval(recoil.pitch, 1.0).toFloat()
                val yaw = ModifierEvaluator.eval(recoil.yaw, 1.0).toFloat()
                compare(pitch.compareTo(1f), "pitch", larger = TextFormatting.RED, out = out)
                compare(yaw.compareTo(1f), "yaw", larger = TextFormatting.RED, out = out)
            }
            "inaccuracy" -> (value as? Map<*, *>)?.let { map ->
                // 上游文案以“精准度”为主语：散布变大时用 decrease 键（红色），变小时用 increase 键（绿色）
                inaccuracyEntry(map["default"] as? Modifier, "inaccuracy", out)
                inaccuracyEntry(map["aim"] as? Modifier, "aim_inaccuracy", out)
                inaccuracyEntry(map["sneak"] as? Modifier, "sneak_inaccuracy", out)
                inaccuracyEntry(map["lie"] as? Modifier, "lie_inaccuracy", out)
            }
            "explosion" -> if ((value as? JsonElement).asObjectOrNull()?.boolean("explode") == true) {
                out += Line(TextFormatting.GOLD, "tooltip.tacz.attachment.explosion")
            }
            "ignite" -> (value as? TACZIgniteValue)?.let { ignite ->
                if (ignite.igniteEntity) out += Line(TextFormatting.GREEN, "tooltip.tacz.attachment.ignite.entity")
                if (ignite.igniteBlock) out += Line(TextFormatting.GREEN, "tooltip.tacz.attachment.ignite.block")
            }
            "silence" -> appendSilence((value as? JsonElement).asObjectOrNull(), defaultFireSoundDistance, out)
            "movement_speed" -> (value as? JsonElement).asObjectOrNull()?.let { speed ->
                movementEntry(speed.float("base"), "movement_speed", out)
                movementEntry(speed.float("aim"), "aim_speed", out)
                movementEntry(speed.float("reload"), "reload_speed", out)
            }
        }
    }

    private fun worseWhenLarger(modifier: Modifier?, base: Double, name: String, out: MutableList<Line>) {
        modifier ?: return
        val delta = (ModifierEvaluator.eval(modifier, base) - base).toFloat()
        compare(delta.compareTo(0f), name, larger = TextFormatting.RED, out = out)
    }

    private fun betterWhenLarger(modifier: Modifier?, base: Double, name: String, out: MutableList<Line>) {
        modifier ?: return
        val value = ModifierEvaluator.eval(modifier, base)
        compare(value.compareTo(base), name, larger = TextFormatting.GREEN, out = out)
    }

    private fun compare(sign: Int, name: String, larger: TextFormatting, out: MutableList<Line>) {
        val smaller = if (larger == TextFormatting.GREEN) TextFormatting.RED else TextFormatting.GREEN
        when {
            sign > 0 -> out += Line(larger, "tooltip.tacz.attachment.$name.increase")
            sign < 0 -> out += Line(smaller, "tooltip.tacz.attachment.$name.decrease")
        }
    }

    private fun inaccuracyEntry(modifier: Modifier?, name: String, out: MutableList<Line>) {
        modifier ?: return
        val delta = (ModifierEvaluator.eval(modifier, 5.0) - 5.0).toFloat()
        when {
            delta > 0f -> out += Line(TextFormatting.RED, "tooltip.tacz.attachment.$name.decrease")
            delta < 0f -> out += Line(TextFormatting.GREEN, "tooltip.tacz.attachment.$name.increase")
        }
    }

    private fun appendSilence(silence: JsonObject?, defaultDistance: Int, out: MutableList<Line>) {
        val distanceModifier = silence?.get("distance")
            ?.let { runCatching { TACZJson.GSON.fromJson(it, Modifier::class.java) }.getOrNull() }
            ?: Modifier(addend = silence?.float("distance_addend")?.toDouble() ?: 0.0)
        val distance = Math.round(ModifierEvaluator.eval(distanceModifier, defaultDistance.toDouble())).toInt()
        // 上游在距离变小时也用了 increase 键（显示成“+ 声音传播距离”），这里改用 decrease 键，颜色保持一致
        compare(distance.compareTo(defaultDistance), "sound_distance", larger = TextFormatting.RED, out = out)
        if (silence?.boolean("use_silence_sound") == true) {
            out += Line(TextFormatting.GREEN, "tooltip.tacz.attachment.silence")
        }
    }

    private fun movementEntry(amount: Float, name: String, out: MutableList<Line>) {
        compare(amount.compareTo(0f), name, larger = TextFormatting.GREEN, out = out)
    }

    private fun JsonElement?.asObjectOrNull(): JsonObject? = this?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.boolean(name: String): Boolean =
        get(name)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrNull() } ?: false

    private fun JsonObject.float(name: String): Float =
        get(name)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asFloat }.getOrNull() } ?: 0f
}
