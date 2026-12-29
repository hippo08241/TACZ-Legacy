package com.tacz.legacy.client.util;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;

/**
 * 1×1 的纯白纹理。画纯色图形时用它代替关闭贴图：
 * 光影包的着色器不理会 GL_TEXTURE_2D 开关，仍会采样当时绑定的纹理，采到透明像素就整块丢弃。
 */
public final class WhiteTexture {
    private static DynamicTexture texture;

    private WhiteTexture() {
    }

    public static void bind() {
        if (texture == null) {
            texture = new DynamicTexture(1, 1);
            texture.getTextureData()[0] = 0xFFFFFFFF;
            texture.updateDynamicTexture();
        }
        GlStateManager.bindTexture(texture.getGlTextureId());
    }
}
