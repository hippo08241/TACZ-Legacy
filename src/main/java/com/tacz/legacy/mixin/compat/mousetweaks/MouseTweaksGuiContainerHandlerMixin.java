package com.tacz.legacy.mixin.compat.mousetweaks;

import com.tacz.legacy.api.item.IAmmoBox;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 光标上是弹药盒时，右键完全交给原版处理。
 *
 * Mouse Tweaks 按下右键后会取消原版的拖动、忽略松开鼠标，再自己补发点击；补发的点击被 {@link MouseTweaksMainMixin}
 * 拦下（否则拖动会反复存取），于是右键存取弹药整个失效。这个方法在 2.10～3.2 各版本里的类名与签名相同。
 */
@Pseudo
@Mixin(targets = "yalter.mousetweaks.handlers.GuiContainerHandler", remap = false)
public abstract class MouseTweaksGuiContainerHandlerMixin {
    @Inject(method = "disableRMBDraggingFunctionality", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void tacz$keepVanillaRightClickWithAmmoBox(CallbackInfoReturnable<Boolean> cir) {
        if (Minecraft.getMinecraft().player.inventory.getItemStack().getItem() instanceof IAmmoBox) {
            cir.setReturnValue(false);
        }
    }
}
