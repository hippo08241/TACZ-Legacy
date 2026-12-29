package com.tacz.legacy.mixin.minecraft.client;

import com.tacz.legacy.client.animation.third.player.PlayerAnimationRenderer;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.RenderPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 优先级高于默认：Aqua Acrobatics 也在 applyRotations 末尾放平趴下的玩家，动作要在它之后 */
@Mixin(value = RenderPlayer.class, priority = 1100)
public abstract class RenderPlayerMixin {
    @Inject(method = "applyRotations(Lnet/minecraft/client/entity/AbstractClientPlayer;FFF)V", at = @At("RETURN"))
    private void tacz$beginAnimation(AbstractClientPlayer player, float ageInTicks, float rotationYaw, float partialTicks, CallbackInfo ci) {
        PlayerAnimationRenderer.begin(player, partialTicks);
    }

    @Inject(method = "doRender(Lnet/minecraft/client/entity/AbstractClientPlayer;DDDFF)V", at = @At("RETURN"))
    private void tacz$endAnimation(AbstractClientPlayer player, double x, double y, double z, float yaw, float partialTicks, CallbackInfo ci) {
        PlayerAnimationRenderer.end();
    }
}
