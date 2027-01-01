package com.tacz.legacy.mixin.minecraft.client;

import com.tacz.legacy.addon.scope.client.ScopePipRenderer;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
public abstract class RenderGlobalMixin {
    /** 原版在画完手之后才把发光描边盖到整个屏幕上；镜片里有放大的画面时已经提前盖过了 */
    @Inject(method = "renderEntityOutlineFramebuffer", at = @At("HEAD"), cancellable = true)
    private void tacz$skipOutlinesPlacedBeforeTheLens(CallbackInfo ci) {
        if (ScopePipRenderer.takeOutlinesPlaced()) {
            ci.cancel();
        }
    }
}
