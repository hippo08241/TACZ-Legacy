package com.tacz.legacy.harness.mixin;

import com.tacz.legacy.api.entity.IGunOperator;
import com.tacz.legacy.api.item.IGun;
import com.tacz.legacy.client.gameplay.LegacyClientPlayerGunBridge;
import com.tacz.legacy.harness.FocusedSmokeRuntime;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** 虚拟屏幕上的窗口没有焦点，本体每 tick 都会取消瞄准；强制瞄准期间把取消改成保持 */
@Mixin(value = LegacyClientPlayerGunBridge.class, remap = false)
public abstract class LegacyClientPlayerGunBridgeMixin {
    @ModifyVariable(method = "setAimState", at = @At("HEAD"), argsOnly = true)
    private boolean harness$keepAiming(boolean aiming, IGunOperator operator) {
        return aiming || FocusedSmokeRuntime.INSTANCE.isForcedAimActive() && IGun.mainHandHoldGun(Minecraft.getMinecraft().player);
    }
}
