package com.tacz.legacy.integration.shaderpack;

import net.minecraftforge.common.MinecraftForge;

/**
 * 光影包状态（上游 OculusCompat）。1.12.2 上有两类实现：OptiFine，以及保留 Iris 公开接口的移植版。
 * 其余代码只通过这里判断，不直接依赖任何一种。
 */
public final class ShaderPacks {
    private ShaderPacks() {
    }

    /** 装有支持光影包的模组时才注册事件 */
    public static void registerIfPresent() {
        if (OptifineShaders.isPresent() || IrisShaders.isPresent()) {
            MinecraftForge.EVENT_BUS.register(ShaderPackStencil.class);
        }
    }

    public static boolean isInUse() {
        return OptifineShaders.isShaderPackLoaded() || IrisShaders.isShaderPackLoaded();
    }

    /**
     * 光影包会把场景从太阳方向多画一遍来生成阴影。
     * 那一遍里不能画枪口火焰和弹壳，也不能记录枪口位置：此时的视图矩阵属于太阳，不属于玩家。
     */
    public static boolean isRenderShadow() {
        return OptifineShaders.isShadowPass() || IrisShaders.isShadowPass();
    }
}
