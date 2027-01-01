package com.tacz.legacy.mixin.minecraft.client;

import net.minecraft.client.renderer.ActiveRenderInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.nio.FloatBuffer;

/** 本帧世界渲染使用的矩阵（setupCameraTransform 之后由 updateRenderInfo 缓存） */
@Mixin(ActiveRenderInfo.class)
public interface ActiveRenderInfoAccessor {
    /** 用于把第三人称枪口的模型视图矩阵换算回世界坐标（上游 captureThirdPersonMuzzle） */
    @Accessor("MODELVIEW")
    static FloatBuffer tacz$getModelview() {
        throw new AssertionError();
    }

    @Accessor("PROJECTION")
    static FloatBuffer tacz$getProjection() {
        throw new AssertionError();
    }
}
