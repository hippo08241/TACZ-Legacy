package com.tacz.legacy.harness.mixin;

import com.tacz.legacy.client.renderer.scope.ScopeThermalRenderer;
import com.tacz.legacy.harness.HarnessLog;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 记录热成像遮罩按镜片区域剔除了多少实体 */
@Mixin(value = ScopeThermalRenderer.class, remap = false)
public abstract class ScopeThermalRendererMixin {
    @Unique
    private static int harness$tested;
    @Unique
    private static int harness$inside;

    @Inject(method = "insideLens", at = @At("RETURN"))
    private static void harness$countCulled(CallbackInfoReturnable<Boolean> cir) {
        harness$tested++;
        harness$inside += cir.getReturnValueZ() ? 1 : 0;
    }

    @Inject(method = "renderMask", at = @At("RETURN"))
    private static void harness$logMask(float partialTicks, CallbackInfoReturnable<Boolean> cir) {
        HarnessLog.logOnce("THERMAL_MASK drawn=" + cir.getReturnValueZ() + " insideLens=" + harness$inside + "/" + harness$tested);
        harness$tested = 0;
        harness$inside = 0;
    }
}
