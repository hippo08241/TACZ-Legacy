package com.tacz.legacy.mixin.minecraft.client;

import com.tacz.legacy.client.animation.third.FirstPersonArm;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelPlayer.class)
public abstract class ModelPlayerMixin {
    @Inject(method = "setRotationAngles", at = @At("RETURN"))
    private void tacz$neutralizeFirstPersonArm(
            float limbSwing, float limbSwingAmount, float ageInTicks,
            float netHeadYaw, float headPitch, float scaleFactor,
            Entity entityIn, CallbackInfo ci
    ) {
        if (FirstPersonArm.isRendering()) {
            FirstPersonArm.neutralize((ModelPlayer) (Object) this);
        }
    }
}
