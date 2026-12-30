package com.tacz.legacy.harness.mixin;

import com.tacz.legacy.client.model.functional.MuzzleFlashRender;
import com.tacz.legacy.harness.CaptureOverrides;
import com.tacz.legacy.harness.HarnessLog;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 截图用：延长枪口火焰的显示时间，并记录它真的被画出来 */
@Mixin(value = MuzzleFlashRender.class, remap = false)
public abstract class MuzzleFlashRenderMixin {
    @ModifyConstant(method = "render", constant = @Constant(longValue = 50L))
    private long harness$holdFlash(long displayMs) {
        return CaptureOverrides.MUZZLE_FLASH_HOLD_MS;
    }

    @ModifyConstant(method = "render", constant = @Constant(floatValue = 25.0f))
    private float harness$holdGrowth(float growMs) {
        return CaptureOverrides.MUZZLE_FLASH_HOLD_MS / 2.0f;
    }

    @Inject(method = "render", at = @At(value = "CONSTANT", args = "floatValue=25.0"))
    private void harness$logVisible(CallbackInfo ci) {
        HarnessLog.logOnce("MUZZLE_FLASH_VISIBLE self=" + MuzzleFlashRender.isSelf
                + " entity=" + (MuzzleFlashRender.thirdPersonEntity == null ? "local" : MuzzleFlashRender.thirdPersonEntity.getName()));
    }
}
