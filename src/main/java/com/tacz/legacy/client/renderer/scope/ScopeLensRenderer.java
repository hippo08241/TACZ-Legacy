package com.tacz.legacy.client.renderer.scope;

import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.client.resource.pojo.display.attachment.ScopeLensConfig;
import com.tacz.legacy.client.util.SceneFramebuffer;
import com.tacz.legacy.common.config.LegacyConfigManager;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import org.apache.commons.io.IOUtils;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.ContextCapabilities;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;

/**
 * 瞄具镜片后处理（上游 1.2.0 ScopeLensRenderer 的 1.12 精简版）。
 * <p>
 * 上游在整帧手部渲染后统一处理并重绘分划；这里在画完目镜遮罩、画分划之前，
 * 在已经设好的模板（镜片透视区域）内就地处理：先把当前画面拷到纹理，再用镜片着色器画一张全屏四边形，
 * 最后照常画分划，所以分划不会被畸变/着色，效果与上游一致。
 * 镜片边缘的距离见 {@link ScopeLensContour}，热成像目标遮罩见 {@link ScopeThermalRenderer}。
 */
public final class ScopeLensRenderer {
    private static final String SHADER_ROOT = "/assets/tacz/shaders/legacy/";
    private static int program = -1;
    private static boolean failed;
    private static int screenTexture = -1;
    private static int textureWidth;
    private static int textureHeight;
    private static final IntBuffer VIEWPORT = BufferUtils.createIntBuffer(16);

    private static int uScreenSize;
    private static int uLensCenter;
    private static int uLensRadius;
    private static int uDistortion;
    private static int uAberration;
    private static int uEdgeWidth;
    private static int uVignetteStrength;
    private static int uVignetteWidth;
    private static int uLensTint;
    private static int uVisionMode;
    private static int uThermalReady;
    private static int uVisionGain;
    private static int uVisionNoise;
    private static int uSensorTime;
    private static int uSampler0;
    private static int uSampler1;
    private static int uSampler2;
    private static int uContourReady;
    private static int uContourRect;
    private static int uContourSize;
    private static int uContourTextureSize;

    private ScopeLensRenderer() {
    }

    /**
     * 在当前模板测试（已设为镜片透视区域）内应用镜片效果。
     *
     * @param bounds 镜片在屏幕上的范围 {minU, minV, maxU, maxV}（0..1）
     * @param stencil 这片目镜的模板值；当前模板测试应为它的按位取反（透视区域）
     * @return 是否已处理
     */
    public static boolean apply(ScopeLensConfig config, float[] bounds, int stencil) {
        // 光影包的多缓冲目标不能就地处理，见 DeferredScopeLens
        if (config == null || bounds == null || !LegacyConfigManager.isScopeLensEnabledForJava() || !SceneFramebuffer.isMainBound()) {
            return false;
        }
        if (bounds[2] - bounds[0] <= 1.0e-5f || bounds[3] - bounds[1] <= 1.0e-5f) {
            return false;
        }
        if (config.getVisionMode().isThermal()) {
            // 下一帧的热成像遮罩只重绘与镜片相交的实体
            ScopeThermalRenderer.recordLens(bounds);
        }
        if (!ensureProgram()) {
            return false;
        }
        VIEWPORT.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, VIEWPORT);
        int x = VIEWPORT.get(0);
        int y = VIEWPORT.get(1);
        int width = VIEWPORT.get(2);
        int height = VIEWPORT.get(3);
        if (x != 0 || y != 0 || width <= 0 || height <= 0) {
            return false;
        }
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean alpha = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean lighting = GL11.glIsEnabled(GL11.GL_LIGHTING);
        // 直接操作 GL：GlStateManager 的纹理单元缓存可能与实际状态不一致，
        // 那样拷贝与采样会落在不同的纹理单元上。结束时原样恢复实际状态，缓存保持不变。
        int previousActiveTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int previousFramebuffer = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        int previousMaskUnitTexture = -1;
        int previousContourUnitTexture = -1;
        try {
            ensureScreenTexture(width, height);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, screenTexture);
            // 先拷贝：绘制目标与采样纹理不能是同一张
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);

            GlStateManager.matrixMode(GL11.GL_PROJECTION);
            GlStateManager.pushMatrix();
            GlStateManager.loadIdentity();
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.pushMatrix();
            GlStateManager.loadIdentity();
            GlStateManager.disableDepth();
            GlStateManager.depthMask(false);
            GlStateManager.disableBlend();
            GlStateManager.disableAlpha();
            GlStateManager.disableCull();
            GlStateManager.disableLighting();

            ScopeLensContour.Lookup contour = usesEdge(config) ? ScopeLensContour.prepare(stencil, width, height, bounds) : null;
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, previousFramebuffer);
            GL11.glViewport(0, 0, width, height);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, screenTexture);

            GL20.glUseProgram(program);
            GL20.glUniform1i(uSampler0, 0);
            GL20.glUniform1i(uSampler2, 2);
            GL20.glUniform1i(uContourReady, contour == null ? 0 : 1);
            if (contour != null) {
                GL13.glActiveTexture(GL13.GL_TEXTURE2);
                previousContourUnitTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, contour.texture);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL20.glUniform4f(uContourRect, contour.x, contour.y, contour.width, contour.height);
                GL20.glUniform2f(uContourSize, contour.mapWidth, contour.mapHeight);
                GL20.glUniform1f(uContourTextureSize, ScopeLensContour.MAX_SIZE);
            }
            boolean thermal = config.getVisionMode().isThermal() && ScopeThermalRenderer.isReady();
            if (thermal) {
                GL13.glActiveTexture(GL13.GL_TEXTURE1);
                previousMaskUnitTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, ScopeThermalRenderer.getMaskTexture());
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
            }
            GL20.glUniform1i(uSampler1, thermal ? 1 : 0);
            GL20.glUniform2f(uScreenSize, width, height);
            GL20.glUniform2f(uLensCenter, (bounds[0] + bounds[2]) * 0.5f, (bounds[1] + bounds[3]) * 0.5f);
            GL20.glUniform2f(uLensRadius, (bounds[2] - bounds[0]) * 0.5f, (bounds[3] - bounds[1]) * 0.5f);
            GL20.glUniform1f(uDistortion, config.getDistortion());
            GL20.glUniform1f(uAberration, config.getAberration());
            GL20.glUniform1f(uEdgeWidth, config.getEdgeWidth());
            GL20.glUniform1f(uVignetteStrength, config.getVignetteStrength());
            GL20.glUniform1f(uVignetteWidth, config.getVignetteWidth());
            float[] tint = config.getLensTint();
            GL20.glUniform3f(uLensTint, tint[0], tint[1], tint[2]);
            // 热成像模式在本帧没有目标遮罩时（ThermalReady = 0）由着色器按普通镜片处理，与上游相同
            GL20.glUniform1i(uVisionMode, config.getVisionMode().ordinal());
            GL20.glUniform1i(uThermalReady, thermal ? 1 : 0);
            GL20.glUniform1f(uVisionGain, config.getVisionGain());
            GL20.glUniform1f(uVisionNoise, config.getVisionNoise());
            GL20.glUniform1f(uSensorTime, (System.currentTimeMillis() % 60000L) / 1000f);

            ScopeLensContour.drawQuad(-1, -1, 1, 1);
            return true;
        } finally {
            GL20.glUseProgram(previousProgram);
            if (previousContourUnitTexture >= 0) {
                GL13.glActiveTexture(GL13.GL_TEXTURE2);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousContourUnitTexture);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
            }
            if (previousMaskUnitTexture >= 0) {
                GL13.glActiveTexture(GL13.GL_TEXTURE1);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousMaskUnitTexture);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
            }
            GlStateManager.matrixMode(GL11.GL_PROJECTION);
            GlStateManager.popMatrix();
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.popMatrix();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
            if (depth) GlStateManager.enableDepth(); else GlStateManager.disableDepth();
            GlStateManager.depthMask(depthMask);
            if (blend) GlStateManager.enableBlend(); else GlStateManager.disableBlend();
            if (alpha) GlStateManager.enableAlpha(); else GlStateManager.disableAlpha();
            if (cull) GlStateManager.enableCull(); else GlStateManager.disableCull();
            if (lighting) GlStateManager.enableLighting(); else GlStateManager.disableLighting();
            GL13.glActiveTexture(previousActiveTexture);
        }
    }

    private static boolean usesEdge(ScopeLensConfig config) {
        return config.getEdgeWidth() > 0.0f || config.getVignetteStrength() > 0.0f && config.getVignetteWidth() > 0.0f;
    }

    private static void ensureScreenTexture(int width, int height) {
        if (screenTexture >= 0 && textureWidth == width && textureHeight == height) {
            return;
        }
        if (screenTexture < 0) {
            screenTexture = GL11.glGenTextures();
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, screenTexture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        textureWidth = width;
        textureHeight = height;
    }

    private static boolean ensureProgram() {
        if (program >= 0) {
            return true;
        }
        if (failed) {
            return false;
        }
        failed = true;
        ContextCapabilities capabilities = GLContext.getCapabilities();
        if (!capabilities.OpenGL20) {
            TACZLegacy.logger.warn("OpenGL 2.0 is not available; scope lens effects are disabled");
            return false;
        }
        try {
            int created = createProgram(SHADER_ROOT + "scope_lens.vsh", SHADER_ROOT + "scope_lens.fsh");
            uScreenSize = GL20.glGetUniformLocation(created, "ScreenSize");
            uLensCenter = GL20.glGetUniformLocation(created, "LensCenter");
            uLensRadius = GL20.glGetUniformLocation(created, "LensRadius");
            uDistortion = GL20.glGetUniformLocation(created, "Distortion");
            uAberration = GL20.glGetUniformLocation(created, "Aberration");
            uEdgeWidth = GL20.glGetUniformLocation(created, "EdgeWidth");
            uVignetteStrength = GL20.glGetUniformLocation(created, "VignetteStrength");
            uVignetteWidth = GL20.glGetUniformLocation(created, "VignetteWidth");
            uLensTint = GL20.glGetUniformLocation(created, "LensTint");
            uVisionMode = GL20.glGetUniformLocation(created, "VisionMode");
            uThermalReady = GL20.glGetUniformLocation(created, "ThermalReady");
            uVisionGain = GL20.glGetUniformLocation(created, "VisionGain");
            uVisionNoise = GL20.glGetUniformLocation(created, "VisionNoise");
            uSensorTime = GL20.glGetUniformLocation(created, "SensorTime");
            uSampler0 = GL20.glGetUniformLocation(created, "Sampler0");
            uSampler1 = GL20.glGetUniformLocation(created, "Sampler1");
            uSampler2 = GL20.glGetUniformLocation(created, "Sampler2");
            uContourReady = GL20.glGetUniformLocation(created, "ContourReady");
            uContourRect = GL20.glGetUniformLocation(created, "ContourRect");
            uContourSize = GL20.glGetUniformLocation(created, "ContourSize");
            uContourTextureSize = GL20.glGetUniformLocation(created, "ContourTextureSize");
            program = created;
            failed = false;
            TACZLegacy.logger.info("Scope lens shader ready");
            return true;
        } catch (Exception e) {
            TACZLegacy.logger.error("Could not load scope lens shader; using normal scopes", e);
            return false;
        }
    }

    /** 编译并链接一个着色器程序（类路径资源）。 */
    static int createProgram(String vertexPath, String fragmentPath) throws java.io.IOException {
        int vertex = compile(GL20.GL_VERTEX_SHADER, read(vertexPath));
        int fragment;
        try {
            fragment = compile(GL20.GL_FRAGMENT_SHADER, read(fragmentPath));
        } catch (RuntimeException | java.io.IOException e) {
            GL20.glDeleteShader(vertex);
            throw e;
        }
        int created = GL20.glCreateProgram();
        GL20.glAttachShader(created, vertex);
        GL20.glAttachShader(created, fragment);
        GL20.glLinkProgram(created);
        GL20.glDeleteShader(vertex);
        GL20.glDeleteShader(fragment);
        if (GL20.glGetProgrami(created, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
            String log = GL20.glGetProgramInfoLog(created, 4096);
            GL20.glDeleteProgram(created);
            throw new IllegalStateException("link failed: " + log);
        }
        return created;
    }

    private static int compile(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
            String log = GL20.glGetShaderInfoLog(shader, 4096);
            GL20.glDeleteShader(shader);
            throw new IllegalStateException("compile failed: " + log);
        }
        return shader;
    }

    private static String read(String path) throws java.io.IOException {
        try (InputStream stream = ScopeLensRenderer.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new java.io.FileNotFoundException(path);
            }
            // LWJGL2 按字符逐字节传给驱动，非 ASCII 注释会变成乱码甚至 NUL，提前替换为空格
            return IOUtils.toString(stream, StandardCharsets.UTF_8).replaceAll("[^\\x00-\\x7F]", " ");
        }
    }
}
