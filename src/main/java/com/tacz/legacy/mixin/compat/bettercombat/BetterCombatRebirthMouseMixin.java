package com.tacz.legacy.mixin.compat.bettercombat;

import com.tacz.legacy.integration.bettercombat.GunMouseInput;
import net.minecraftforge.client.event.MouseEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Better Combat Rebirth（modid bettercombatmod）：近处有实体时它直接发送攻击并取消鼠标事件，
 * 开火键收不到按下，枪不开火只挥拳；右键时又会用副手武器攻击。它连已取消的事件也接收，只能在这里跳过。
 */
@Pseudo
@Mixin(targets = "bettercombat.mod.client.handler.EventHandlersClient", remap = false)
public abstract class BetterCombatRebirthMouseMixin {
    @Inject(method = "onMouseEvent", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void tacz$leaveMouseToGun(MouseEvent event, CallbackInfo ci) {
        if (GunMouseInput.isHoldingGun()) {
            ci.cancel();
        }
    }
}
