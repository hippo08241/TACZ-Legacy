package com.tacz.legacy.client.renderer.scope;

import com.tacz.legacy.TACZLegacy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import javax.annotation.Nullable;
import java.nio.ByteBuffer;

/**
 * 镜片轮廓的距离场（移植自上游 1.2.0 ScopeLensContour）：把实际可见的目镜区域（模板值）写成遮罩，
 * 再用 jump flood 求出每个像素最近的镜片外像素。镜片的暗角、畸变按到真实轮廓的距离变化，方形镜片和被镜框挡住一部分的
 * 镜片因此与上游一致。着色器或帧缓冲不可用时返回 null，镜片着色器退回椭圆近似。
 */
final class ScopeLensContour {
    static final int MAX_SIZE = 512;
    private static final String SHADER_ROOT = "/assets/tacz/shaders/legacy/";
    private static final int STENCIL_ATTACHMENT = GL30.GL_STENCIL_ATTACHMENT;

    private static boolean failed;
    private static int maskProgram = -1;
    private static int seedProgram;
    private static int floodProgram;
    private static int maskFramebuffer = -1;
    private static int maskTexture = -1;
    private static int maskWidth;
    private static int maskHeight;
    private static int maskDepthBuffer = -1;
    private static final int[] MAP_FRAMEBUFFERS = {-1, -1};
    private static final int[] MAP_TEXTURES = {-1, -1};

    private ScopeLensContour() {
    }

    /**
     * 由 ScopeLensRenderer 在设好全屏四边形状态（单位矩阵，关闭深度、混合、剔除）后调用。
     * 返回后帧缓冲、视口、程序和 0 号纹理单元的绑定由调用方恢复；模板函数在这里恢复为只画透视区域。
     *
     * @param stencil 这片目镜的模板值；透视区域是它的按位取反，两者合起来是整片镜片，与开镜进度无关
     * @param bounds  镜片在屏幕上的范围 {minU, minV, maxU, maxV}
     */
    @Nullable
    static Lookup prepare(int stencil, int screenWidth, int screenHeight, float[] bounds) {
        Framebuffer main = Minecraft.getMinecraft().getFramebuffer();
        if (failed || main == null || !main.isStencilEnabled() || main.framebufferWidth != screenWidth || main.framebufferHeight != screenHeight) {
            return null;
        }
        // 四周留出 2 像素作为镜片外的种子
        int x = clamp(Math.floor((double) bounds[0] * screenWidth) - 2, screenWidth);
        int y = clamp(Math.floor((double) bounds[1] * screenHeight) - 2, screenHeight);
        int width = clamp(Math.ceil((double) bounds[2] * screenWidth) + 2, screenWidth) - x;
        int height = clamp(Math.ceil((double) bounds[3] * screenHeight) + 2, screenHeight) - y;
        if (width <= 0 || height <= 0) {
            return null;
        }
        try {
            ensureResources(main);
        } catch (Exception e) {
            failed = true;
            TACZLegacy.logger.error("Could not set up the scope lens contour; using elliptical lens edges", e);
            return null;
        }
        float scale = Math.min(1.0f, (float) MAX_SIZE / Math.max(width, height));
        int mapWidth = Math.min(MAX_SIZE, Math.max(1, (int) Math.ceil(width * scale)));
        int mapHeight = Math.min(MAX_SIZE, Math.max(1, (int) Math.ceil(height * scale)));

        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, maskFramebuffer);
        GL11.glViewport(0, 0, screenWidth, screenHeight);
        GL20.glUseProgram(maskProgram);
        float left = 2.0f * x / screenWidth - 1.0f;
        float bottom = 2.0f * y / screenHeight - 1.0f;
        float right = 2.0f * (x + width) / screenWidth - 1.0f;
        float top = 2.0f * (y + height) / screenHeight - 1.0f;
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        uniform(maskProgram, "Value", 0.0f);
        drawQuad(left, bottom, right, top);
        GL11.glEnable(GL11.GL_STENCIL_TEST);
        uniform(maskProgram, "Value", 1.0f);
        GL11.glStencilFunc(GL11.GL_EQUAL, stencil, 0xFF);
        drawQuad(left, bottom, right, top);
        GL11.glStencilFunc(GL11.GL_EQUAL, ~stencil & 0xFF, 0xFF);
        drawQuad(left, bottom, right, top);
        GL11.glDisable(GL11.GL_STENCIL_TEST);

        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, MAP_FRAMEBUFFERS[0]);
        GL11.glViewport(0, 0, mapWidth, mapHeight);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, maskTexture);
        GL20.glUseProgram(seedProgram);
        uniform(seedProgram, "SourceSize", screenWidth, screenHeight);
        uniform(seedProgram, "MapSize", mapWidth, mapHeight);
        GL20.glUniform4f(GL20.glGetUniformLocation(seedProgram, "MaskRect"), x, y, width, height);
        drawQuad(-1, -1, 1, 1);

        GL20.glUseProgram(floodProgram);
        uniform(floodProgram, "MapSize", mapWidth, mapHeight);
        uniform(floodProgram, "PixelScale", (float) width / mapWidth, (float) height / mapHeight);
        uniform(floodProgram, "TextureSize", MAX_SIZE);
        int source = 0;
        for (int step = Integer.highestOneBit(Math.max(mapWidth, mapHeight) - 1); step > 0; step >>= 1) {
            source = flood(source, step);
        }
        // JFA+1：多条边、角争抢最近种子时减少误差
        source = flood(source, 1);
        GL11.glEnable(GL11.GL_STENCIL_TEST);
        return new Lookup(MAP_TEXTURES[source], x, y, width, height, mapWidth, mapHeight);
    }

    private static int flood(int source, int step) {
        int destination = 1 - source;
        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, MAP_FRAMEBUFFERS[destination]);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, MAP_TEXTURES[source]);
        uniform(floodProgram, "JumpStep", step);
        drawQuad(-1, -1, 1, 1);
        return destination;
    }

    private static int clamp(double value, int max) {
        return (int) Math.max(0, Math.min(max, value));
    }

    private static void uniform(int program, String name, float value) {
        GL20.glUniform1f(GL20.glGetUniformLocation(program, name), value);
    }

    private static void uniform(int program, String name, float x, float y) {
        GL20.glUniform2f(GL20.glGetUniformLocation(program, name), x, y);
    }

    static void drawQuad(float left, float bottom, float right, float top) {
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(left, bottom);
        GL11.glVertex2f(right, bottom);
        GL11.glVertex2f(right, top);
        GL11.glVertex2f(left, top);
        GL11.glEnd();
    }

    private static void ensureResources(Framebuffer main) throws java.io.IOException {
        if (maskProgram < 0) {
            seedProgram = ScopeLensRenderer.createProgram(SHADER_ROOT + "scope_lens.vsh", SHADER_ROOT + "scope_lens_seed.fsh");
            floodProgram = ScopeLensRenderer.createProgram(SHADER_ROOT + "scope_lens.vsh", SHADER_ROOT + "scope_lens_distance.fsh");
            maskProgram = ScopeLensRenderer.createProgram(SHADER_ROOT + "scope_lens.vsh", SHADER_ROOT + "scope_lens_mask.fsh");
        }
        for (int i = 0; i < MAP_TEXTURES.length; i++) {
            if (MAP_TEXTURES[i] < 0) {
                MAP_TEXTURES[i] = createTexture(-1, MAX_SIZE, MAX_SIZE);
                MAP_FRAMEBUFFERS[i] = OpenGlHelper.glGenFramebuffers();
                attach(MAP_FRAMEBUFFERS[i], MAP_TEXTURES[i], -1);
            }
        }
        if (maskFramebuffer < 0) {
            maskFramebuffer = OpenGlHelper.glGenFramebuffers();
        }
        // 与主帧缓冲共用深度模板缓冲；窗口大小改变时主帧缓冲会重建
        if (maskWidth != main.framebufferWidth || maskHeight != main.framebufferHeight || maskDepthBuffer != main.depthBuffer) {
            maskTexture = createTexture(maskTexture, main.framebufferWidth, main.framebufferHeight);
            attach(maskFramebuffer, maskTexture, main.depthBuffer);
            maskWidth = main.framebufferWidth;
            maskHeight = main.framebufferHeight;
            maskDepthBuffer = main.depthBuffer;
        }
    }

    private static int createTexture(int existing, int width, int height) {
        int texture = existing < 0 ? GL11.glGenTextures() : existing;
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        // 种子坐标按字节编码，不能插值
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        return texture;
    }

    private static void attach(int framebuffer, int texture, int depthStencilBuffer) {
        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, framebuffer);
        OpenGlHelper.glFramebufferTexture2D(OpenGlHelper.GL_FRAMEBUFFER, OpenGlHelper.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
        if (depthStencilBuffer >= 0) {
            OpenGlHelper.glFramebufferRenderbuffer(OpenGlHelper.GL_FRAMEBUFFER, OpenGlHelper.GL_DEPTH_ATTACHMENT, OpenGlHelper.GL_RENDERBUFFER, depthStencilBuffer);
            OpenGlHelper.glFramebufferRenderbuffer(OpenGlHelper.GL_FRAMEBUFFER, STENCIL_ATTACHMENT, OpenGlHelper.GL_RENDERBUFFER, depthStencilBuffer);
        }
        int status = OpenGlHelper.glCheckFramebufferStatus(OpenGlHelper.GL_FRAMEBUFFER);
        if (status != OpenGlHelper.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("incomplete framebuffer 0x" + Integer.toHexString(status));
        }
    }

    static final class Lookup {
        final int texture;
        final int x;
        final int y;
        final int width;
        final int height;
        final int mapWidth;
        final int mapHeight;

        private Lookup(int texture, int x, int y, int width, int height, int mapWidth, int mapHeight) {
            this.texture = texture;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.mapWidth = mapWidth;
            this.mapHeight = mapHeight;
        }
    }
}
