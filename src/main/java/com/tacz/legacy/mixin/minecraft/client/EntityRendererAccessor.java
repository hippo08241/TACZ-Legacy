package com.tacz.legacy.mixin.minecraft.client;

import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(EntityRenderer.class)
public interface EntityRendererAccessor {
    @Invoker("setupFog")
    void tacz$setupFog(int startCoords, float partialTicks);

    @Invoker("renderRainSnow")
    void tacz$renderRainSnow(float partialTicks);

    @Accessor("fogColorRed")
    float tacz$getFogRed();

    @Accessor("fogColorGreen")
    float tacz$getFogGreen();

    @Accessor("fogColorBlue")
    float tacz$getFogBlue();
}
