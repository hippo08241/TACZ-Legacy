package com.tacz.legacy.harness.mixin;

import com.tacz.legacy.client.renderer.scope.ScopeLensRenderer;
import com.tacz.legacy.client.resource.pojo.display.attachment.ScopeLensConfig;
import com.tacz.legacy.harness.HarnessLog;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 记录镜片后处理是否生效 */
@Mixin(value = ScopeLensRenderer.class, remap = false)
public abstract class ScopeLensRendererMixin {
    @Inject(method = "apply", at = @At("RETURN"))
    private static void harness$logApplied(ScopeLensConfig config, float[] bounds, int stencil, CallbackInfoReturnable<Boolean> cir) {
        HarnessLog.logOnce("SCOPE_LENS_APPLIED mode=" + (config == null ? "none" : config.getVisionMode()) + " applied=" + cir.getReturnValueZ());
    }
}
