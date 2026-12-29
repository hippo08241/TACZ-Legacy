package com.tacz.legacy.mixin.compat.mousetweaks;

import com.tacz.legacy.api.item.IAmmoBox;
import net.minecraft.item.ItemStack;
import org.lwjgl.input.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 右键拖动时不让 Mouse Tweaks 对弹药盒补发点击：弹药盒的右键由 ContainerMixin 处理，多出来的点击会让存取重复执行。
 *
 * 正式版 2.x 与 Unofficial 3.x 共用同一个 modid，但内部类的包名与字段不同，
 * 因此只注入两边都有、签名里只含原版类型的 areStacksCompatible——两处右键拖动点击都要先经过它。
 */
@Pseudo
@Mixin(targets = "yalter.mousetweaks.Main", remap = false)
public abstract class MouseTweaksMainMixin {
    @Inject(method = "areStacksCompatible", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private static void tacz$skipAmmoBoxOnRightDrag(ItemStack a, ItemStack b, CallbackInfoReturnable<Boolean> cir) {
        if (Mouse.isButtonDown(1) && (a.getItem() instanceof IAmmoBox || b.getItem() instanceof IAmmoBox)) {
            cir.setReturnValue(false);
        }
    }
}
