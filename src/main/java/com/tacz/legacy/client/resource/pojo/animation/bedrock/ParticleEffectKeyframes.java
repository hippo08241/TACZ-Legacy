package com.tacz.legacy.client.resource.pojo.animation.bedrock;

import com.tacz.legacy.api.client.animation.ParticleEffectData;
import it.unimi.dsi.fastutil.doubles.Double2ObjectRBTreeMap;

/** 基岩版动画的 {@code particle_effects}：时间（秒）→ 粒子 */
public class ParticleEffectKeyframes {
    private final Double2ObjectRBTreeMap<ParticleEffectData> keyframes;

    public ParticleEffectKeyframes(Double2ObjectRBTreeMap<ParticleEffectData> keyframes) {
        this.keyframes = keyframes;
    }

    public Double2ObjectRBTreeMap<ParticleEffectData> getKeyframes() {
        return keyframes;
    }
}
