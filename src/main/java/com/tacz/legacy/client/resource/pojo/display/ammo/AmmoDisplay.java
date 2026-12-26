package com.tacz.legacy.client.resource.pojo.display.ammo;

import com.google.gson.annotations.SerializedName;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;

/**
 * Ammo display POJO — deserialized from gun pack ammo display JSON.
 * Port of upstream TACZ AmmoDisplay.
 */
public class AmmoDisplay {
    @SerializedName("model")
    private ResourceLocation modelLocation;

    @SerializedName("texture")
    private ResourceLocation modelTexture;

    @Nullable
    @SerializedName("slot")
    private ResourceLocation slotTextureLocation;

    @Nullable
    @SerializedName("entity")
    private AmmoEntityDisplay ammoEntity;

    @Nullable
    @SerializedName("shell")
    private ShellDisplay shellDisplay;

    @Nullable
    @SerializedName("transform")
    private AmmoTransform transform;

    @SerializedName("tracer_color")
    private String tracerColor = "0xFFFFFF";

    /** 子弹飞行时的拖尾粒子（枪的 ammo.particle 优先） */
    @Nullable
    @SerializedName("particle")
    private AmmoParticle particle;

    @Nullable
    @SerializedName("hit_surface_particles")
    private java.util.List<HitSurfaceParticle> hitSurfaceParticles;

    /** 命中方块的方块碎屑数量，null 为默认 3 */
    @Nullable
    @SerializedName("hit_block_particle_count")
    private Integer hitBlockParticleCount;

    @SerializedName("enable_bullet_hole")
    private boolean bulletHoleEnabled = true;

    @Nullable
    public AmmoParticle getParticle() {
        return particle;
    }

    @Nullable
    public java.util.List<HitSurfaceParticle> getHitSurfaceParticles() {
        return hitSurfaceParticles;
    }

    @Nullable
    public Integer getHitBlockParticleCount() {
        return hitBlockParticleCount == null ? null : Math.max(hitBlockParticleCount, 0);
    }

    public boolean isBulletHoleEnabled() {
        return bulletHoleEnabled;
    }

    public ResourceLocation getModelLocation() {
        return modelLocation;
    }

    public ResourceLocation getModelTexture() {
        return modelTexture;
    }

    @Nullable
    public ResourceLocation getSlotTextureLocation() {
        return slotTextureLocation;
    }

    @Nullable
    public AmmoEntityDisplay getAmmoEntity() {
        return ammoEntity;
    }

    @Nullable
    public ShellDisplay getShellDisplay() {
        return shellDisplay;
    }

    @Nullable
    public AmmoTransform getTransform() {
        return transform;
    }

    public String getTracerColor() {
        return tracerColor;
    }

    /**
     * Post-deserialization texture path conversion.
     * Converts short texture names to full resource paths.
     */
    public void init() {
        if (modelTexture != null) {
            modelTexture = expandTexturePath(modelTexture);
        }
        if (slotTextureLocation != null) {
            slotTextureLocation = expandTexturePath(slotTextureLocation);
        }
        if (ammoEntity != null && ammoEntity.modelTexture != null) {
            ammoEntity.modelTexture = expandTexturePath(ammoEntity.modelTexture);
        }
        if (shellDisplay != null && shellDisplay.modelTexture != null) {
            shellDisplay.modelTexture = expandTexturePath(shellDisplay.modelTexture);
        }
    }

    private static ResourceLocation expandTexturePath(ResourceLocation shortId) {
        return new ResourceLocation(shortId.getNamespace(), "textures/" + shortId.getPath() + ".png");
    }
}
