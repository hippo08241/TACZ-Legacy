package com.tacz.legacy.harness.mixin;

import com.tacz.legacy.client.model.BedrockAttachmentModel;
import com.tacz.legacy.harness.HarnessLog;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 记录瞄具是否真的用模板缓冲绘制（没有模板缓冲时会退回普通模型） */
@Mixin(value = BedrockAttachmentModel.class, remap = false)
public abstract class BedrockAttachmentModelMixin {
    @Shadow
    private ItemStack attachmentItem;

    @Inject(
            method = {"renderBoth", "renderSight", "renderScope"},
            at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glClearStencil(I)V", ordinal = 0)
    )
    private void harness$logStencil(CallbackInfo ci) {
        HarnessLog.logOnce("OPTIC_STENCIL_RENDERED attachment=" + HarnessLog.attachmentId(attachmentItem) + " mode=" + ci.getId());
    }
}
