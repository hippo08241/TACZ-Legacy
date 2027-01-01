package com.tacz.legacy.mixin.minecraft.client;

import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.shader.Framebuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

@Mixin(RenderGlobal.class)
public interface RenderGlobalAccessor {
    /** 主画面的可见区块列表。元素是原版的私有类，用 {@link RenderInformationAccessor} 读取 */
    @Accessor("renderInfos")
    List<Object> tacz$getRenderInfos();

    @Accessor("renderInfos")
    void tacz$setRenderInfos(List<Object> renderInfos);

    /** 发光描边的帧缓冲，大小与屏幕相同；显卡不支持时为 null */
    @Accessor("entityOutlineFramebuffer")
    Framebuffer tacz$getOutlineFramebuffer();

    /** 最近一次画实体时是否有发光的实体 */
    @Accessor("entityOutlinesRendered")
    boolean tacz$hasOutlines();
}
