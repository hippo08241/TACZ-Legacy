package com.tacz.legacy.harness.mixin;

import com.tacz.legacy.client.particle.FirstPersonParticleSystem;
import com.tacz.legacy.harness.CaptureOverrides;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** 截图用：放慢第一人称枪口粒子 */
@Mixin(value = FirstPersonParticleSystem.class, remap = false)
public abstract class FirstPersonParticleSystemMixin {
    @ModifyVariable(method = "tick", at = @At("STORE"), ordinal = 0)
    private float harness$scaleTime(float seconds) {
        return seconds * CaptureOverrides.PARTICLE_TIME_SCALE;
    }
}
