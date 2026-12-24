package com.tacz.legacy.mixin.minecraft.client;

import com.tacz.legacy.client.model.functional.MuzzleFlashRender;
import com.tacz.legacy.client.renderer.other.HumanoidGunShowRender;
import net.minecraft.client.renderer.entity.layers.LayerHeldItem;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 手持物品层渲染完后，把副手和快捷栏里的枪挂在身上（与上游 ItemInHandLayerMixin 一致）。
 */
@Mixin(LayerHeldItem.class)
public abstract class LayerHeldItemMixin {
    @Inject(method = "doRenderLayer", at = @At("HEAD"), require = 1)
    private void tacz$markLayerEntity(EntityLivingBase entity, float limbSwing, float limbSwingAmount, float partialTicks,
                                      float ageInTicks, float netHeadYaw, float headPitch, float scale, CallbackInfo ci) {
        // 第三人称枪口火焰需要知道手里的枪属于谁（上游 ThirdPersonMuzzleParticleManager.currentEntity）
        MuzzleFlashRender.currentLayerEntity = entity;
    }

    @Inject(method = "doRenderLayer", at = @At("TAIL"), require = 1)
    private void tacz$renderGunsOnBody(EntityLivingBase entity, float limbSwing, float limbSwingAmount, float partialTicks,
                                       float ageInTicks, float netHeadYaw, float headPitch, float scale, CallbackInfo ci) {
        MuzzleFlashRender.currentLayerEntity = null;
        HumanoidGunShowRender.renderGun(entity);
    }
}
