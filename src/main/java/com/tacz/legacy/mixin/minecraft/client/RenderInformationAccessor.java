package com.tacz.legacy.mixin.minecraft.client;

import net.minecraft.client.renderer.chunk.RenderChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** {@link RenderGlobalAccessor#tacz$getRenderInfos()} 里的元素 */
@Mixin(targets = "net.minecraft.client.renderer.RenderGlobal$ContainerLocalRenderInformation")
public interface RenderInformationAccessor {
    @Accessor("renderChunk")
    RenderChunk tacz$getRenderChunk();
}
