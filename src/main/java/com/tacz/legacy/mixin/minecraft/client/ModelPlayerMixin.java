package com.tacz.legacy.mixin.minecraft.client;

import com.tacz.legacy.client.animation.third.FirstPersonArm;
import com.tacz.legacy.client.animation.third.GunPosedModel;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelPlayer.class)
public abstract class ModelPlayerMixin {
    /** 趴下时 Aqua Acrobatics 会提前结束 ModelBiped 的计算；在把角度复制给外层皮肤之前补上持枪姿势 */
    @Inject(
            method = "setRotationAngles",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/model/ModelPlayer;copyModelAngles(Lnet/minecraft/client/model/ModelRenderer;Lnet/minecraft/client/model/ModelRenderer;)V",
                    ordinal = 0
            )
    )
    private void tacz$applyGunPose(
            float limbSwing, float limbSwingAmount, float ageInTicks,
            float netHeadYaw, float headPitch, float scaleFactor,
            Entity entityIn, CallbackInfo ci
    ) {
        ((GunPosedModel) this).tacz$applyGunPose(entityIn);
    }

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
