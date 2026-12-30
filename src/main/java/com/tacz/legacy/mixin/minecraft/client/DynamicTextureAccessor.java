package com.tacz.legacy.mixin.minecraft.client;

import net.minecraft.client.renderer.texture.DynamicTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(DynamicTexture.class)
public interface DynamicTextureAccessor {
    @Mutable
    @Accessor("dynamicTextureData")
    void tacz$setTextureData(int[] pixels);
}
