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

    /** 当前绑定的帧缓冲的深度附件 */
    public static Depth depth() {
        Framebuffer main = Minecraft.getMinecraft().getFramebuffer();
        if (!canQueryAttachments() || bound() == 0) {
            return new Depth(GL30.GL_RENDERBUFFER, main == null ? 0 : Math.max(0, main.depthBuffer), main != null && main.isStencilEnabled());
        }
        int type = attachment(GL30.GL_DEPTH_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE);
        if (type != GL30.GL_RENDERBUFFER && type != GL11.GL_TEXTURE) {
            return new Depth(GL30.GL_RENDERBUFFER, 0, false);
        }
        return new Depth(type, attachment(GL30.GL_DEPTH_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME),
                attachment(GL30.GL_STENCIL_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) != GL11.GL_NONE);
    }

    /**
     * 场景的深度（可能带模板），供自己的帧缓冲共用。
     * 原版主帧缓冲用的是渲染缓冲，光影包和一些渲染模组（例如 CrankShaft）换成了纹理，两种都要能接上。
     */
    public static final class Depth {
        private final int type;
        private final int name;
        private final boolean stencil;

        private Depth(int type, int name, boolean stencil) {
            this.type = type;
            this.name = name;
            this.stencil = stencil;
        }

        public boolean isPresent() {
            return name != 0;
        }

        public boolean isTexture() {
            return type == GL11.GL_TEXTURE;
        }

        public int getName() {
            return name;
        }

        /** 接到当前绑定的帧缓冲上；withStencil 为真时连同模板 */
        public void attach(boolean withStencil) {
            attach(OpenGlHelper.GL_DEPTH_ATTACHMENT);
            if (withStencil && stencil) {
                attach(GL30.GL_STENCIL_ATTACHMENT);
            }
        }

        private void attach(int attachment) {
            if (isTexture()) {
                OpenGlHelper.glFramebufferTexture2D(OpenGlHelper.GL_FRAMEBUFFER, attachment, GL11.GL_TEXTURE_2D, name, 0);
            } else {
                OpenGlHelper.glFramebufferRenderbuffer(OpenGlHelper.GL_FRAMEBUFFER, attachment, OpenGlHelper.GL_RENDERBUFFER, name);
            }
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Depth && ((Depth) other).type == type && ((Depth) other).name == name && ((Depth) other).stencil == stencil;
        }

        @Override
        public int hashCode() {
            return name * 31 + type;
        }
    }

    private static boolean canQueryAttachments() {
        return GLContext.getCapabilities().OpenGL30;
    }

    private static int attachment(int attachment, int parameter) {
        return GL30.glGetFramebufferAttachmentParameteri(GL30.GL_FRAMEBUFFER, attachment, parameter);
    }
}
