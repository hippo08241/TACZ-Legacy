package com.tacz.legacy.harness.mixin;

import com.tacz.legacy.client.model.BedrockGunModel;
import com.tacz.legacy.client.model.functional.ShellRender;
import com.tacz.legacy.harness.HarnessLog;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 记录抛壳：动画请求抛壳（SHELL_POP）与弹壳模型真的被画出（SHELL_VISIBLE） */
@Mixin(value = ShellRender.class, remap = false)
public abstract class ShellRenderMixin {
    @Shadow
    @Final
    private BedrockGunModel bedrockGunModel;

    @Inject(method = "addShell", at = @At("RETURN"))
    private void harness$logPop(CallbackInfo ci) {
        HarnessLog.log("SHELL_POP gun=" + HarnessLog.gunId(bedrockGunModel.getCurrentGunItem()));
    }

    @Inject(method = "renderSingleShell", at = @At(value = "INVOKE", target = "Lcom/tacz/legacy/client/model/BedrockAmmoModel;render()V"))
    private void harness$logVisible(CallbackInfo ci) {
        HarnessLog.shellsDrawn++;
        HarnessLog.logOnce("SHELL_VISIBLE gun=" + HarnessLog.gunId(bedrockGunModel.getCurrentGunItem())
                + " model=" + (bedrockGunModel.getShellRenderAsset() == null ? "ammo" : "gun_display"));
    }
}
