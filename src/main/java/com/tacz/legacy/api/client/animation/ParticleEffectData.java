package com.tacz.legacy.api.client.animation;

import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;

/** 动画 {@code particle_effects} 里的一次粒子请求。定位骨骼与上游一样只读取、不使用：粒子都绑定在枪口。 */
public final class ParticleEffectData {
    private final ResourceLocation effect;
    @Nullable
    private final String locator;

    public ParticleEffectData(ResourceLocation effect, @Nullable String locator) {
        this.effect = effect;
        this.locator = locator;
    }

    public ResourceLocation getEffect() {
        return effect;
    }

    @Nullable
    public String getLocator() {
        return locator;
    }
}
