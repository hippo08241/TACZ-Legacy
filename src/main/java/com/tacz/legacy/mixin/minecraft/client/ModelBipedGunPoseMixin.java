package com.tacz.legacy.mixin.minecraft.client;

import com.tacz.legacy.client.animation.third.ArmPose;
import com.tacz.legacy.client.animation.third.FirstPersonArm;
import com.tacz.legacy.client.animation.third.GunPosedModel;
import com.tacz.legacy.client.animation.third.ThirdPersonGunPose;
import com.tacz.legacy.client.animation.third.player.ModelRestPose;
import com.tacz.legacy.client.animation.third.player.PlayerAnimationRenderer;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 第三人称持枪姿势（上游 HumanoidModelMixin 与 PlayerAnimator 的 PlayerModelMixin） */
@Mixin(ModelBiped.class)
public abstract class ModelBipedGunPoseMixin implements GunPosedModel {
    /** 动作改过的数值；从来没有播放过动作时为 null */
    @Unique
    private ModelRestPose tacz$restPose;

    @Unique
    private boolean tacz$posed;

    /** 用枪的生物的双臂角度；从来没有用过时为 null */
    @Unique
    private ArmPose tacz$arms;

    @Unique
    private boolean tacz$keepArms;

    @Inject(method = "setRotationAngles", at = @At("HEAD"))
    private void tacz$beginPose(
            float limbSwing, float limbSwingAmount, float ageInTicks,
            float netHeadYaw, float headPitch, float scaleFactor,
            Entity entityIn, CallbackInfo ci
    ) {
        tacz$posed = false;
        tacz$keepArms = false;
        if (tacz$restPose != null) {
            tacz$restPose.restore();
        }
    }

    /** 原版姿势计算完成后覆盖。子类（僵尸等）之后再改的角度仍然有效；ModelPlayer 之后才把角度复制给外层皮肤 */
    @Inject(method = "setRotationAngles", at = @At("RETURN"))
    private void tacz$endPose(
            float limbSwing, float limbSwingAmount, float ageInTicks,
            float netHeadYaw, float headPitch, float scaleFactor,
            Entity entityIn, CallbackInfo ci
    ) {
        tacz$applyGunPose(entityIn);
    }

    /**
     * 子类也算完之后、画之前：
     * 趴下时 Aqua Acrobatics 会提前结束 setRotationAngles，上面的注入不会执行（盔甲模型）；僵尸等会再改双臂（见 {@link ArmPose}）。
     */
    @Inject(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/model/ModelBiped;setRotationAngles(FFFFFFLnet/minecraft/entity/Entity;)V",
                    shift = At.Shift.AFTER
            )
    )
    private void tacz$poseBeforeRender(
            Entity entityIn, float limbSwing, float limbSwingAmount, float ageInTicks,
            float netHeadYaw, float headPitch, float scale, CallbackInfo ci
    ) {
        tacz$applyGunPose(entityIn);
        if (tacz$keepArms) {
            tacz$arms.restore((ModelBiped) (Object) this);
        }
    }

    @Override
    public void tacz$applyGunPose(Entity entity) {
        if (tacz$posed || FirstPersonArm.isRendering() || !(entity instanceof EntityLivingBase)) {
            return;
        }
        tacz$posed = true;
        ModelBiped model = (ModelBiped) (Object) this;
        if (ThirdPersonGunPose.apply(model, (EntityLivingBase) entity) && ArmPose.isNeeded(entity)) {
            if (tacz$arms == null) {
                tacz$arms = new ArmPose();
            }
            tacz$arms.save(model);
            tacz$keepArms = true;
        }
        if (PlayerAnimationRenderer.isAnimating(entity)) {
            if (tacz$restPose == null) {
                tacz$restPose = new ModelRestPose(model);
            }
            tacz$restPose.save();
            PlayerAnimationRenderer.animate(model, entity);
        }
    }
}
