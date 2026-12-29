package com.tacz.legacy.integration.optifine;

import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.client.renderer.scope.ScopeLensRenderer;
import com.tacz.legacy.client.resource.pojo.display.attachment.ScopeLensConfig;
import com.tacz.legacy.client.util.SceneFramebuffer;
import com.tacz.legacy.common.config.LegacyConfigManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * 使用光影包时的瞄具镜片后处理。
 * <p>
 * 平时镜片效果在画手部的途中就地处理；光影包的手部画在多缓冲目标里，颜色要等合成之后才有。
 * 因此与上游 1.2.0 一样先记录：保存镜片的模板和分划的绘制方法，等光影包合成完毕再处理主画面，最后重画分划。
 */
public final class DeferredScopeLens {
    private static final List<Lens> PENDING = new ArrayList<>();
    private static final IntBuffer VIEWPORT = BufferUtils.createIntBuffer(16);
    /** 只用它的模板 */
    private static Framebuffer mask;

    private DeferredScopeLens() {
    }

    /**
     * 画手部时调用，当前模板应已写好全部镜片。
     *
     * @return 是否已记录；此时调用方不要再画分划
     */
    public static boolean capture(ScopeLensConfig config, float[] bounds, int stencil, Runnable division) {
        if (config == null || bounds == null || !LegacyConfigManager.isScopeLensEnabledForJava()
                || !OptifineCompat.isShaderPackLoaded() || OptifineCompat.isRenderShadow() || SceneFramebuffer.isMainBound()) {
            return false;
        }
        Framebuffer main = Minecraft.getMinecraft().getFramebuffer();
        VIEWPORT.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, VIEWPORT);
        // 光影包可以用别的分辨率渲染，那时遮罩与最终画面对不上（上游同样跳过）
        if (!main.isStencilEnabled() || VIEWPORT.get(0) != 0 || VIEWPORT.get(1) != 0
                || VIEWPORT.get(2) != main.framebufferWidth || VIEWPORT.get(3) != main.framebufferHeight) {
            return false;
        }
        if (PENDING.isEmpty()) {
            // 所有镜片的模板已一次写好，保存一份即可
            int scene = SceneFramebuffer.bound();
            prepareMask(main.framebufferWidth, main.framebufferHeight);
            blitStencil(scene, mask.framebufferObject, main.framebufferWidth, main.framebufferHeight);
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, scene);
        }
        PENDING.add(new Lens(config, bounds, stencil, division));
        return true;
    }

    /** 新的一帧开始：丢掉上一帧没画完的 */
    static void discard() {
        PENDING.clear();
    }

    /** 光影包合成完毕后调用 */
    public static void flush() {
        if (PENDING.isEmpty()) {
            return;
        }
        Framebuffer main = Minecraft.getMinecraft().getFramebuffer();
        try {
            if (main.framebufferWidth != mask.framebufferWidth || main.framebufferHeight != mask.framebufferHeight) {
                return;
            }
            blitStencil(mask.framebufferObject, main.framebufferObject, main.framebufferWidth, main.framebufferHeight);
            main.bindFramebuffer(true);
            GL11.glEnable(GL11.GL_STENCIL_TEST);
            GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
            for (Lens lens : PENDING) {
                GL11.glStencilFunc(GL11.GL_EQUAL, ~lens.stencil & 0xFF, 0xFF);
                ScopeLensRenderer.apply(lens.config, lens.bounds, lens.stencil);
                lens.drawDivision();
            }
        } catch (RuntimeException e) {
            TACZLegacy.logger.warn("Could not draw the scope lens over the shader pack", e);
        } finally {
            PENDING.clear();
            GL11.glStencilFunc(GL11.GL_ALWAYS, 0, 0xFF);
            GL11.glDisable(GL11.GL_STENCIL_TEST);
        }
    }

    private static void prepareMask(int width, int height) {
        if (mask != null && mask.framebufferWidth == width && mask.framebufferHeight == height) {
            return;
        }
        if (mask != null) {
            mask.deleteFramebuffer();
        }
        mask = new Framebuffer(width, height, true);
        mask.enableStencil();
    }

    private static void blitStencil(int from, int to, int width, int height) {
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, from);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, to);
        GL30.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL11.GL_STENCIL_BUFFER_BIT, GL11.GL_NEAREST);
    }

    private static final class Lens {
        private final ScopeLensConfig config;
        private final float[] bounds;
        private final int stencil;
        private final Runnable division;
        private final FloatBuffer projection = BufferUtils.createFloatBuffer(16);
        private final FloatBuffer modelView = BufferUtils.createFloatBuffer(16);
        private final int texture;
        private final float brightnessX = OpenGlHelper.lastBrightnessX;
        private final float brightnessY = OpenGlHelper.lastBrightnessY;

        private Lens(ScopeLensConfig config, float[] bounds, int stencil, Runnable division) {
            this.config = config;
            this.bounds = bounds;
            this.stencil = stencil;
            this.division = division;
            GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projection);
            GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, modelView);
            texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        }

        /** 用记录时的矩阵、纹理和亮度重画分划；镜片范围由模板限制，主帧缓冲里没有手部深度可比 */
        private void drawDivision() {
            Minecraft mc = Minecraft.getMinecraft();
            GlStateManager.matrixMode(GL11.GL_PROJECTION);
            GlStateManager.pushMatrix();
            GL11.glLoadMatrix(projection);
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.pushMatrix();
            GL11.glLoadMatrix(modelView);
            GlStateManager.disableDepth();
            GlStateManager.enableRescaleNormal();
            GlStateManager.enableAlpha();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            RenderHelper.enableStandardItemLighting();
            mc.entityRenderer.enableLightmap();
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, brightnessX, brightnessY);
            GlStateManager.enableTexture2D();
            GlStateManager.bindTexture(texture);
            try {
                division.run();
            } finally {
                mc.entityRenderer.disableLightmap();
                RenderHelper.disableStandardItemLighting();
                GlStateManager.disableRescaleNormal();
                GlStateManager.enableDepth();
                GlStateManager.matrixMode(GL11.GL_PROJECTION);
                GlStateManager.popMatrix();
                GlStateManager.matrixMode(GL11.GL_MODELVIEW);
                GlStateManager.popMatrix();
            }
        }
    }
}
