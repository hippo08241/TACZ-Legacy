package com.tacz.legacy.mixin.minecraft.client;

import net.minecraft.client.renderer.ActiveRenderInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.nio.FloatBuffer;

/**
 * 读取本帧世界渲染使用的视图矩阵（setupCameraTransform 之后由 updateRenderInfo 缓存），
 * 用于把第三人称枪口的模型视图矩阵换算回世界坐标（上游 captureThirdPersonMuzzle）。
 */
@Mixin(ActiveRenderInfo.class)
public interface ActiveRenderInfoAccessor {
    @Accessor("MODELVIEW")
    static FloatBuffer tacz$getModelview() {
        throw new AssertionError();
    }
}
