package com.tacz.legacy.client.resource.pojo.display.gun;

import com.google.gson.JsonElement;
import com.google.gson.annotations.SerializedName;
import com.tacz.legacy.client.particle.SmokeDirectionData;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;

/**
 * 枪口效果（上游 1.2.0 MuzzleFlash）。
 * type=default：旧的四边形火光；type=renew：snowstorm 粒子（火光 + 枪烟）。
 */
public class MuzzleFlash {
    public enum Type {
        @SerializedName("default")
        DEFAULT,
        @SerializedName("renew")
        RENEW
    }

    public static final ResourceLocation DEFAULT_FIRST_PERSON_FLASH = new ResourceLocation("tacz", "muzzle_flash");
    public static final ResourceLocation DEFAULT_FIRST_PERSON_SMOKE = new ResourceLocation("tacz", "muzzle_flash_smoke");
    public static final ResourceLocation DEFAULT_THIRD_PERSON_FLASH = new ResourceLocation("tacz", "muzzle_flash");
    public static final ResourceLocation DEFAULT_THIRD_PERSON_SMOKE = new ResourceLocation("tacz", "muzzle_flash_smoke");

    @SerializedName("type")
    private Type type = Type.DEFAULT;

    @SerializedName("texture")
    protected ResourceLocation texture = null;

    @SerializedName("scale")
    private float scale = 1;

    /** Renew 开火时第一人称枪械的最低方块光，0 表示不额外照明。 */
    @SerializedName("flash_light_level")
    private int flashLightLevel = 15;

    /** 缺省为默认粒子；显式写 null 表示不生成。 */
    @SerializedName("first_person_flash")
    private ResourceLocation firstPersonFlash = DEFAULT_FIRST_PERSON_FLASH;

    @SerializedName("first_person_smoke")
    private ResourceLocation firstPersonSmoke = DEFAULT_FIRST_PERSON_SMOKE;

    @SerializedName("third_person_flash")
    private ResourceLocation thirdPersonFlash = DEFAULT_THIRD_PERSON_FLASH;

    @SerializedName("third_person_smoke")
    private ResourceLocation thirdPersonSmoke = DEFAULT_THIRD_PERSON_SMOKE;

    /** 粒子初速度倍率（v.muzzle_speed / v.smoke_vel） */
    @SerializedName("initial_speed_scale")
    private float initialSpeedScale = 1.0f;

    /** 枪烟粒子数量（v.smoke_count），0 表示用粒子定义内置默认值 */
    @SerializedName("smoke_particle_count")
    private float smokeParticleCount = 0f;

    /** 枪烟尺寸倍率（v.smoke_size），0 表示用粒子定义内置默认大小 */
    @SerializedName("smoke_scale")
    private float smokeScale = 0f;

    @Nullable
    @SerializedName("smoke_direction")
    private JsonElement smokeDirection = null;

    @Nullable
    @SerializedName("smoke_directions")
    private JsonElement smokeDirections = null;

    @Nullable
    @SerializedName("smoke_spread_angle")
    private Float smokeSpreadAngle = null;

    @Nullable
    @SerializedName("smoke_spread")
    private Float smokeSpread = null;

    public Type getType() {
        return type == null ? Type.DEFAULT : type;
    }

    public boolean isRenew() {
        return getType() == Type.RENEW;
    }

    public ResourceLocation getTexture() {
        return texture;
    }

    public float getScale() {
        return scale;
    }

    public int getFlashLightLevel() {
        return Math.max(0, Math.min(15, flashLightLevel));
    }

    @Nullable
    public ResourceLocation getFirstPersonFlashId() {
        return firstPersonFlash;
    }

    @Nullable
    public ResourceLocation getFirstPersonSmokeId() {
        return firstPersonSmoke;
    }

    @Nullable
    public ResourceLocation getThirdPersonFlashId() {
        return thirdPersonFlash;
    }

    @Nullable
    public ResourceLocation getThirdPersonSmokeId() {
        return thirdPersonSmoke;
    }

    public float getInitialSpeedScale() {
        return Float.isFinite(initialSpeedScale) ? initialSpeedScale : 1.0f;
    }

    public float getSmokeParticleCount() {
        return Float.isFinite(smokeParticleCount) ? smokeParticleCount : 0f;
    }

    public float getSmokeScale() {
        return Float.isFinite(smokeScale) && smokeScale > 0f ? smokeScale : 0f;
    }

    @Nullable
    public SmokeDirectionData.Config getSmokeDirectionConfig() {
        return SmokeDirectionData.parse(smokeDirections, smokeSpreadAngle, smokeDirection, smokeSpread);
    }
}
