package com.tacz.legacy.harness.mixin;

import com.tacz.legacy.client.renderer.entity.RenderKineticBullet;
import com.tacz.legacy.common.entity.EntityKineticBullet;
import com.tacz.legacy.harness.CaptureOverrides;
import com.tacz.legacy.harness.FocusedSmokeRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 截图用：放大曳光弹道，并通知测试流程弹道已经画出 */
@Mixin(value = RenderKineticBullet.class, remap = false)
public abstract class RenderKineticBulletMixin {
    @ModifyConstant(method = "renderTracer", constant = {@Constant(doubleValue = 0.85), @Constant(doubleValue = 0.8)})
    private double harness$scaleLength(double factor) {
        return factor * CaptureOverrides.TRACER_LENGTH;
    }

    @ModifyConstant(method = "renderTracer", constant = @Constant(floatValue = 0.005f))
    private float harness$scaleWidth(float width) {
        return width * CaptureOverrides.TRACER_SIZE;
    }

    @Inject(
            method = "renderTracer",
            at = @At(value = "INVOKE", target = "Lcom/tacz/legacy/client/renderer/entity/RenderKineticBullet;drawTracerModel(FFF)Z")
    )
    private void harness$tracerDrawn(EntityKineticBullet entity, String color, float partialTicks, double x, double y, double z, CallbackInfo ci) {
        FocusedSmokeRuntime.INSTANCE.markTracerFrameObserved("entityId=" + entity.getEntityId() + " tick=" + entity.ticksExisted + " color=" + color);
    }
}
