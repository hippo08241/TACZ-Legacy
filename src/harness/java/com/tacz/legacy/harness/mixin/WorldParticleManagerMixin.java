package com.tacz.legacy.harness.mixin;

import com.tacz.legacy.client.particle.WorldParticleManager;
import com.tacz.legacy.harness.CaptureOverrides;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** 截图用：放慢世界中的枪口粒子 */
@Mixin(value = WorldParticleManager.class, remap = false)
public abstract class WorldParticleManagerMixin {
    @ModifyVariable(method = "tick", at = @At("STORE"), ordinal = 0)
    private float harness$scaleTime(float seconds) {
        return seconds * CaptureOverrides.PARTICLE_TIME_SCALE;
    }
}
