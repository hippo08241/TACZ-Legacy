package com.tacz.legacy.mixin.minecraft.client;

import net.minecraft.client.gui.inventory.GuiContainerCreative;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(GuiContainerCreative.class)
public interface GuiContainerCreativeAccessor {
    @Accessor("currentScroll")
    void tacz$setCurrentScroll(float value);
}
