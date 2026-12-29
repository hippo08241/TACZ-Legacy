package com.tacz.legacy.client.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

/**
 * 当前真正绑定的场景帧缓冲。
 * <p>
 * 平时就是 Minecraft 的主帧缓冲；光影包（OptiFine 等）会把世界和手部画进自己的帧缓冲，合成之后才写回主帧缓冲。
 * 因此模板、深度和回绑都要以“当前绑定的”为准，不能默认是主帧缓冲。
 */
public final class SceneFramebuffer {
    private SceneFramebuffer() {
    }

    public static int bound() {
        return GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
    }

    /** 当前绑定的是否为 Minecraft 主帧缓冲 */
    public static boolean isMainBound() {
        Framebuffer main = Minecraft.getMinecraft().getFramebuffer();
        return main != null && OpenGlHelper.isFramebufferEnabled() && bound() == main.framebufferObject;
    }

    /** 当前绑定的帧缓冲是否带模板 */
    public static boolean hasStencil() {
        if (isMainBound()) {
            return Minecraft.getMinecraft().getFramebuffer().isStencilEnabled();
        }
        return canQueryAttachments() && bound() != 0 && attachment(GL30.GL_STENCIL_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) != GL11.GL_NONE;
    }

    /** 当前帧缓冲的深度附件为纹理时返回纹理号，否则返回 0 */
    public static int depthTexture() {
        if (!canQueryAttachments() || bound() == 0
                || attachment(GL30.GL_DEPTH_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) != GL11.GL_TEXTURE) {
            return 0;
        }
        return attachment(GL30.GL_DEPTH_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
    }

    private static boolean canQueryAttachments() {
        return GLContext.getCapabilities().OpenGL30;
    }

    private static int attachment(int attachment, int parameter) {
        return GL30.glGetFramebufferAttachmentParameteri(GL30.GL_FRAMEBUFFER, attachment, parameter);
    }
}
