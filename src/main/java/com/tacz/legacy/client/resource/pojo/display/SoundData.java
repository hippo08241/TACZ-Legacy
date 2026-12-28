package com.tacz.legacy.client.resource.pojo.display;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.google.gson.annotations.JsonAdapter;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;
import java.lang.reflect.Type;
import java.util.Objects;
import java.util.Random;

/**
 * 显示文件中的一个音效（上游 1.2.0 SoundData）。兼容字符串（旧形式，只有 id）与对象形式
 * {@code {"id", "volume", "pitch", "volume_random_range", "pitch_random_range"}}。
 * 未填写的响度/音调使用调用处的默认值。
 */
@JsonAdapter(SoundData.Deserializer.class)
public final class SoundData {
    private final ResourceLocation sound;
    @Nullable
    private final Float volume;
    @Nullable
    private final Float pitch;
    private final float volumeRandomRange;
    private final float pitchRandomRange;

    private SoundData(ResourceLocation sound, @Nullable Float volume, @Nullable Float pitch, float volumeRandomRange, float pitchRandomRange) {
        this.sound = sound;
        this.volume = volume;
        this.pitch = pitch;
        this.volumeRandomRange = volumeRandomRange;
        this.pitchRandomRange = pitchRandomRange;
    }

    public static SoundData of(ResourceLocation sound) {
        return new SoundData(sound, null, null, 0, 0);
    }

    public static SoundData of(ResourceLocation sound, @Nullable Float volume, @Nullable Float pitch, float volumeRandomRange, float pitchRandomRange) {
        return new SoundData(sound, volume, pitch, volumeRandomRange, pitchRandomRange);
    }

    /** 音效 id：优先使用 tacz_sounds 下的音源，不存在时回退到 sounds.json 中注册的同名音效事件。 */
    public ResourceLocation getSound() {
        return sound;
    }

    @Nullable
    public Float getVolume() {
        return volume;
    }

    @Nullable
    public Float getPitch() {
        return pitch;
    }

    public float getVolumeRandomRange() {
        return volumeRandomRange;
    }

    public float getPitchRandomRange() {
        return pitchRandomRange;
    }

    /** 最终响度：未配置时使用 fallback，有 volume_random_range 时在 ±range 内随机，不小于 0。 */
    public float resolveVolume(Random random, float fallback) {
        float base = volume != null ? volume : fallback;
        if (volumeRandomRange > 0) {
            base += (random.nextFloat() * 2 - 1) * volumeRandomRange;
        }
        return Math.max(0, base);
    }

    /** 最终音调：未配置时使用 fallback，有 pitch_random_range 时在 ±range 内随机，大于 0。 */
    public float resolvePitch(Random random, float fallback) {
        float base = pitch != null ? pitch : fallback;
        if (pitchRandomRange > 0) {
            base += (random.nextFloat() * 2 - 1) * pitchRandomRange;
        }
        return Math.max(0.0001f, base);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof SoundData)) {
            return false;
        }
        SoundData that = (SoundData) o;
        return Float.compare(that.volumeRandomRange, volumeRandomRange) == 0
                && Float.compare(that.pitchRandomRange, pitchRandomRange) == 0
                && sound.equals(that.sound)
                && Objects.equals(volume, that.volume)
                && Objects.equals(pitch, that.pitch);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sound, volume, pitch, volumeRandomRange, pitchRandomRange);
    }

    @Override
    public String toString() {
        return "SoundData{sound=" + sound + ", volume=" + volume + ", pitch=" + pitch
                + ", volumeRandomRange=" + volumeRandomRange + ", pitchRandomRange=" + pitchRandomRange + '}';
    }

    /** 与上游相同的校验：id 必填，volume ≥ 0，pitch > 0，随机范围 ≥ 0。 */
    public static final class Deserializer implements JsonDeserializer<SoundData> {
        @Override
        public SoundData deserialize(JsonElement json, Type typeOfT, JsonDeserializationContext context) throws JsonParseException {
            if (json.isJsonPrimitive()) {
                JsonPrimitive primitive = json.getAsJsonPrimitive();
                if (!primitive.isString()) {
                    throw new JsonParseException("Sound must be a string id or an object, got: " + json);
                }
                return SoundData.of(new ResourceLocation(primitive.getAsString()));
            }
            if (!json.isJsonObject()) {
                throw new JsonParseException("Sound must be a string id or an object, got: " + json);
            }
            JsonObject object = json.getAsJsonObject();
            JsonElement idElement = object.get("id");
            if (idElement == null || !idElement.isJsonPrimitive() || !idElement.getAsJsonPrimitive().isString()) {
                throw new JsonParseException("Sound object requires a string \"id\" field, got: " + json);
            }
            ResourceLocation sound = new ResourceLocation(idElement.getAsString());
            Float volume = null;
            if (object.has("volume")) {
                float v = object.get("volume").getAsFloat();
                if (v < 0) {
                    throw new JsonParseException("Sound volume must be >= 0, got: " + json);
                }
                volume = v;
            }
            Float pitch = null;
            if (object.has("pitch")) {
                float p = object.get("pitch").getAsFloat();
                if (p <= 0) {
                    throw new JsonParseException("Sound pitch must be > 0, got: " + json);
                }
                pitch = p;
            }
            float volumeRandomRange = 0;
            if (object.has("volume_random_range")) {
                volumeRandomRange = object.get("volume_random_range").getAsFloat();
                if (volumeRandomRange < 0) {
                    throw new JsonParseException("Sound volume_random_range must be >= 0, got: " + json);
                }
            }
            float pitchRandomRange = 0;
            if (object.has("pitch_random_range")) {
                pitchRandomRange = object.get("pitch_random_range").getAsFloat();
                if (pitchRandomRange < 0) {
                    throw new JsonParseException("Sound pitch_random_range must be >= 0, got: " + json);
                }
            }
            return new SoundData(sound, volume, pitch, volumeRandomRange, pitchRandomRange);
        }
    }
}
