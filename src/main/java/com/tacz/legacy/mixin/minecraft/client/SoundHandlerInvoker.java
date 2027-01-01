package com.tacz.legacy.mixin.minecraft.client;

import net.minecraft.client.audio.SoundHandler;
import net.minecraft.client.audio.SoundList;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.io.InputStream;
import java.util.Map;

@Mixin(SoundHandler.class)
public interface SoundHandlerInvoker {
    @Invoker("getSoundMap")
    Map<String, SoundList> tacz$getSoundMap(InputStream stream);

    @Invoker("loadSoundResource")
    void tacz$loadSoundResource(ResourceLocation location, SoundList sounds);
}
