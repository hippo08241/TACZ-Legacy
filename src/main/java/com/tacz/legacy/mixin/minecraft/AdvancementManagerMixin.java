package com.tacz.legacy.mixin.minecraft;

import com.tacz.legacy.common.advancement.GunPackAdvancements;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementManager;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.Map;

/** 读完存档和模组的进度之后，加上枪包里的进度（1.12 没有对应的事件） */
@Mixin(AdvancementManager.class)
public abstract class AdvancementManagerMixin {
    @ModifyArg(
            method = "reload",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/advancements/AdvancementList;loadAdvancements(Ljava/util/Map;)V")
    )
    private Map<ResourceLocation, Advancement.Builder> tacz$addGunPackAdvancements(Map<ResourceLocation, Advancement.Builder> builders) {
        GunPackAdvancements.addTo(builders);
        return builders;
    }
}
