package com.tacz.legacy.mixin.compat.bettercombat;

import com.tacz.legacy.integration.bettercombat.GunMouseInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Immersive Combat（modid bettercombat）：两个方法返回 false 表示这次点击按原版处理。
 *
 * 它的物品黑名单设置也有同样的作用，但只管左键：主手持枪时仍会用副手武器攻击，而且要玩家自己填写。
 */
@Pseudo
@Mixin(targets = "bettercombat.mod.client.EventHandlersClient", remap = false)
public abstract class ImmersiveCombatMouseMixin {
    @Inject(method = {"overwriteLeftClick", "overwriteRightClick"}, at = @At("HEAD"), cancellable = true, require = 2, remap = false)
    private void tacz$leaveMouseToGun(CallbackInfoReturnable<Boolean> cir) {
        if (GunMouseInput.isHoldingGun()) {
            cir.setReturnValue(false);
        }
    }
}
