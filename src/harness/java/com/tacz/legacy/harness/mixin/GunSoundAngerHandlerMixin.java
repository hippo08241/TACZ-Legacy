package com.tacz.legacy.harness.mixin;

import com.tacz.legacy.common.event.GunSoundAngerHandler;
import com.tacz.legacy.harness.FocusedSmokeRuntime;
import net.minecraft.entity.player.EntityPlayerMP;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 记录枪声实际激怒了多少怪物 */
@Mixin(value = GunSoundAngerHandler.class, remap = false)
public abstract class GunSoundAngerHandlerMixin {
    @Inject(method = "angerMobs", at = @At("RETURN"))
    private void harness$countAngered(EntityPlayerMP player, int neutralRadius, int hostileRadius, CallbackInfo ci) {
        FocusedSmokeRuntime.INSTANCE.countAngeredMobs(player, Math.max(neutralRadius, hostileRadius));
    }
}
