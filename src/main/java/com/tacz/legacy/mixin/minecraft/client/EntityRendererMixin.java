package com.tacz.legacy.mixin.minecraft.client;

import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.api.client.event.RenderItemInHandBobEvent;
import com.tacz.legacy.api.client.event.RenderLevelBobEvent;
import com.tacz.legacy.api.item.IGun;
import com.tacz.legacy.client.gameplay.AimSensitivityHooks;
import com.tacz.legacy.client.renderer.other.GunHurtBobTweak;
import com.tacz.legacy.client.event.FirstPersonFovHooks;
import com.tacz.legacy.common.config.LegacyConfigManager;
import com.tacz.legacy.integration.shaderpack.DeferredScopeLens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraftforge.common.MinecraftForge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 第一人称摄像机与手部渲染的改动（上游 GameRendererMixin 与 MouseHandlerMixin）。
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    /** 接下来的摇晃属于手部渲染（true）还是世界渲染（false） */
    @Unique
    private boolean tacz$renderingHand;

    /**
     * 两种渲染都会先用 getFOVModifier 建立投影矩阵再处理摇晃，且只有世界渲染使用 FOV 设置，借此区分。
     * 不直接改 renderHand：OptiFine 把它的内容移到了另一个重载里（上游同样如此处理）。
     */
    @Inject(method = "getFOVModifier", at = @At("HEAD"))
    private void tacz$trackRenderType(float partialTicks, boolean useFOVSetting, CallbackInfoReturnable<Float> cir) {
        tacz$renderingHand = !useFOVSetting;
    }

    /** 光影包合成完毕、HUD 之前 */
    @Inject(method = "renderWorld", at = @At("RETURN"))
    private void tacz$drawDeferredScopeLenses(float partialTicks, long finishTimeNano, CallbackInfo ci) {
        DeferredScopeLens.flush();
    }

    @Inject(method = "applyBobbing", at = @At("HEAD"), cancellable = true)
    private void tacz$onBobView(float partialTicks, CallbackInfo ci) {
        if (MinecraftForge.EVENT_BUS.post(tacz$renderingHand ? new RenderItemInHandBobEvent.BobView() : new RenderLevelBobEvent.BobView())) {
            ci.cancel();
        }
    }

    @Inject(method = "getFOVModifier", at = @At("RETURN"), cancellable = true)
    private void tacz$applyGunScopeFov(float partialTicks, boolean useFOVSetting, CallbackInfoReturnable<Float> cir) {
        float resolved = FirstPersonFovHooks.applyFovModifier(cir.getReturnValue(), partialTicks, useFOVSetting);
        cir.setReturnValue(resolved);
    }

    /**
     * 被子弹击中时按开枪那把枪的 hurt_bob_tweak_multiplier 代替原版受伤晃动（上游 GameRendererMixin#onBobHurt）。
     */
    @Inject(method = "hurtCameraEffect", at = @At("HEAD"), cancellable = true)
    private void tacz$gunHurtBobTweak(float partialTicks, CallbackInfo ci) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.getRenderViewEntity() instanceof EntityPlayerSP) {
            EntityPlayerSP player = (EntityPlayerSP) mc.getRenderViewEntity();
            if (player.getHealth() > 0.0F && GunHurtBobTweak.apply(player, partialTicks)) {
                ci.cancel();
                return;
            }
        }
        if (MinecraftForge.EVENT_BUS.post(tacz$renderingHand ? new RenderItemInHandBobEvent.BobHurt() : new RenderLevelBobEvent.BobHurt())) {
            ci.cancel();
        }
    }

    /**
     * 持枪时减弱第一人称受伤倾斜（与上游 GameRendererMixin#tacz$scaleHeldGunHurtTilt 一致，倍率由 GunHurtBobMultiplier 配置）。
     * hurtCameraEffect 中依次调用 rotate：死亡旋转(0)、-受击方向(1)、受伤倾斜(2)、+受击方向(3)，只缩放第 3 次。
     * 1.12 的本地玩家 attackedAtYaw 恒为 0（侧向倾斜），因此不需要上游的正面/背面减半。
     */
    @ModifyArg(
            method = "hurtCameraEffect",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/GlStateManager;rotate(FFFF)V",
                    ordinal = 2
            ),
            index = 0,
            require = 1
    )
    private float tacz$scaleHeldGunHurtTilt(float angle) {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayerSP player = mc.player;
        if (player == null || mc.gameSettings.thirdPersonView != 0 || mc.getRenderViewEntity() != player
                || player.getHealth() <= 0.0F || !(player.getHeldItemMainhand().getItem() instanceof IGun)) {
            return angle;
        }
        float scaled = angle * LegacyConfigManager.gunHurtBobMultiplierForJava();
        if (tacz$focusedSmoke && angle != 0.0F && !tacz$loggedHurtTilt) {
            tacz$loggedHurtTilt = true;
            TACZLegacy.logger.info("[FocusedSmoke] HURT_TILT_SCALED angle={} scaled={}", angle, scaled);
        }
        return scaled;
    }

    /**
     * 持枪时按开镜倍率修正鼠标灵敏度、趴下时限制俯仰角（上游 MouseHandlerMixin#reduceSensitivity）。
     * updateCameraAndRender 中普通与平滑镜头两处 EntityPlayerSP#turn 调用都会修改。
     */
    @ModifyArg(
            method = "updateCameraAndRender",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/entity/EntityPlayerSP;turn(FF)V"),
            index = 0
    )
    private float tacz$scaleTurnYaw(float yaw) {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        return player == null ? yaw : AimSensitivityHooks.modifyYaw(player, yaw);
    }

    @ModifyArg(
            method = "updateCameraAndRender",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/entity/EntityPlayerSP;turn(FF)V"),
            index = 1
    )
    private float tacz$scaleTurnPitch(float pitch) {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        return player == null ? pitch : AimSensitivityHooks.modifyPitch(player, pitch);
    }

    private static final boolean tacz$focusedSmoke = Boolean.getBoolean("tacz.focusedSmoke");
    private static boolean tacz$loggedHurtTilt = false;
}
