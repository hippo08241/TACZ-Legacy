package com.tacz.legacy.client.resource.serialize;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.tacz.legacy.api.client.animation.ParticleEffectData;
import com.tacz.legacy.client.resource.pojo.animation.bedrock.ParticleEffectKeyframes;
import it.unimi.dsi.fastutil.doubles.Double2ObjectRBTreeMap;
import net.minecraft.util.JsonUtils;
import net.minecraft.util.ResourceLocation;

import java.lang.reflect.Type;
import java.util.Map;

/**
 * 读取动画的 {@code "particle_effects"}：时间 → 粒子 ID，或带 {@code effect} 和 {@code locator} 的对象。
 * 不是数字的时间和没有写粒子的条目会跳过。
 */
public class ParticleEffectKeyframesSerializer implements JsonDeserializer<ParticleEffectKeyframes> {
    @Override
    public ParticleEffectKeyframes deserialize(JsonElement json, Type type, JsonDeserializationContext context) throws JsonParseException {
        Double2ObjectRBTreeMap<ParticleEffectData> keyframes = new Double2ObjectRBTreeMap<>();
        if (json.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
                ParticleEffectData data = readEffect(entry.getValue());
                if (data == null) {
                    continue;
                }
                try {
                    keyframes.put(Double.parseDouble(entry.getKey()), data);
                } catch (NumberFormatException ignored) {
                    // 上游同样跳过
                }
            }
        }
        return new ParticleEffectKeyframes(keyframes);
    }

    private static ParticleEffectData readEffect(JsonElement value) {
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
            return new ParticleEffectData(new ResourceLocation(value.getAsString()), null);
        }
        if (value.isJsonObject()) {
            JsonObject object = value.getAsJsonObject();
            String locator = object.has("locator") ? JsonUtils.getString(object, "locator") : null;
            return new ParticleEffectData(new ResourceLocation(JsonUtils.getString(object, "effect")), locator);
        }
        return null;
    }
}
