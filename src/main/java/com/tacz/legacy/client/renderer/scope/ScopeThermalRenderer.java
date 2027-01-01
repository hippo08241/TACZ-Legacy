package com.tacz.legacy.client.renderer.scope;

import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.addon.scope.client.ScopePipRenderer;
import com.tacz.legacy.api.item.IAttachment;
import com.tacz.legacy.api.item.IGun;
import com.tacz.legacy.api.item.attachment.AttachmentType;
import com.tacz.legacy.client.gameplay.ClientAimingProgress;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.client.resource.index.ClientAttachmentIndex;
import com.tacz.legacy.client.resource.pojo.display.attachment.ScopeLensConfig;
import com.tacz.legacy.client.util.SceneFramebuffer;
import com.tacz.legacy.common.config.LegacyConfigManager;
import com.tacz.legacy.common.config.ThermalImagingConfigRead;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL20;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * 热成像瞄具的目标遮罩（上游 1.2.0 ScopeThermalRenderer 的 1.12 版）。
 * <p>
 * 上游录制本帧实体的原始绘制；1.12 没有可包装的缓冲源，这里在世界渲染末尾用原版“发光描边”同样的方式
 * （{@code RenderManager#setRenderOutlines}）把热源实体再画一遍纯白剪影到遮罩纹理里。遮罩借用场景深度缓冲
 * （只读、带深度偏移），所以墙后的实体不会显示。描边模式不画名字、阴影、火焰和盔甲/手持物品层，
 * 因此遮罩只有身体轮廓。热源规则见 {@link ThermalImagingConfigRead}（上游的实体标签改为客户端配置的黑/白名单）。
 */
public final class ScopeThermalRenderer {
    private static final String SHADER_ROOT = "/assets/tacz/shaders/legacy/";
    private static final float DEPTH_BIAS_FACTOR = -1.0f;
    private static final float DEPTH_BIAS_UNITS = -2.0f;
    private static final IntBuffer VIEWPORT = BufferUtils.createIntBuffer(16);
    private static final FloatBuffer CLEAR_COLOR = BufferUtils.createFloatBuffer(16);

    private static int program = -1;
    private static boolean failed;
    private static int uSampler0;
    /** 整个屏幕大小的遮罩，镜片后处理按屏幕坐标读取它 */
    private static final MaskTarget SCREEN = new MaskTarget();
    /** 附加内容“只放大镜片”的镜片画面的遮罩，画瞄具时放到 SCREEN 里镜片的位置 */
    private static final MaskTarget LENS = new MaskTarget();
    private static boolean lensReady;
    private static final FloatBuffer MATRIX_BUFFER = BufferUtils.createFloatBuffer(16);
    private static boolean ready;
    /** 本帧手部渲染中热成像镜片的屏幕范围（并集）；下一帧生成遮罩时用于剔除。 */
    private static float[] currentLensRect;
    private static float[] previousLensRect;

    private ScopeThermalRenderer() {
    }

    /** 本帧遮罩是否可用；只在世界渲染后、本帧手部渲染期间有效。 */
    public static boolean isReady() {
        return ready && SCREEN.texture >= 0;
    }

    public static int getMaskTexture() {
        return SCREEN.texture;
    }

    /** 由镜片渲染记录热成像镜片的屏幕范围 {minU, minV, maxU, maxV}。 */
    public static void recordLens(float[] bounds) {
        currentLensRect = ThermalLensCulling.union(currentLensRect, bounds);
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            ready = false;
            lensReady = lensReady && ScopePipRenderer.isReady();
            previousLensRect = currentLensRect;
            currentLensRect = null;
        }
    }

    @SubscribeEvent
    public static void onRenderWorldLast(RenderWorldLastEvent event) {
        ready = false;
        // 只放大镜片时，遮罩在画镜片里的世界时生成（renderLensMask）
        if (!enabled(event.getPartialTicks()) || ScopePipRenderer.isReady()) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        ready = tryRenderMask(event.getPartialTicks(), SCREEN, mc.getFramebuffer().framebufferWidth, mc.getFramebuffer().framebufferHeight);
    }

    /** 镜片里的世界画完、它的帧缓冲和投影仍然有效时调用（ScopePipRenderer） */
    public static void renderLensMask(float partialTicks, int size) {
        lensReady = enabled(partialTicks) && tryRenderMask(partialTicks, LENS, size, size);
    }

    /**
     * 画瞄具时把镜片画面的遮罩放到屏幕遮罩里镜片的位置，之后与平常一样处理。
     *
     * @param draw 用与镜片画面相同的位置画出给定的纹理
     */
    public static void placeLensMask(IntConsumer draw) {
        if (!lensReady) {
            return;
        }
        Framebuffer main = Minecraft.getMinecraft().getFramebuffer();
        int scene = SceneFramebuffer.bound();
        boolean stencil = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
        SCREEN.ensure(main.framebufferWidth, main.framebufferHeight);
        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, SCREEN.framebuffer);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        try {
            draw.accept(LENS.texture);
            ready = true;
        } finally {
            if (stencil) GL11.glEnable(GL11.GL_STENCIL_TEST);
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, scene);
        }
    }

    private static boolean tryRenderMask(float partialTicks, MaskTarget target, int width, int height) {
        try {
            return renderMask(partialTicks, target, width, height);
        } catch (RuntimeException e) {
            failed = true;
            TACZLegacy.logger.error("Scope thermal mask failed; thermal scopes will use the normal lens", e);
            return false;
        }
    }

    private static boolean enabled(float partialTicks) {
        if (failed || !LegacyConfigManager.isScopeLensEnabledForJava() || !LegacyConfigManager.isScopeThermalEnabledForJava()) {
            return false;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null || mc.player == null || mc.getRenderViewEntity() != mc.player
                || mc.gameSettings.thirdPersonView != 0 || mc.gameSettings.hideGUI
                || !OpenGlHelper.isFramebufferEnabled()) {
            return false;
        }
        if (ClientAimingProgress.get(mc.player, partialTicks) <= 0.001f) {
            return false;
        }
        return hasThermalScope(mc.player.getHeldItemMainhand());
    }

    private static boolean hasThermalScope(ItemStack gunItem) {
        IGun gun = IGun.getIGunOrNull(gunItem);
        if (gun == null) {
            return false;
        }
        ItemStack scope = gun.getAttachment(gunItem, AttachmentType.SCOPE);
        if (scope.isEmpty()) {
            scope = gun.getBuiltinAttachment(gunItem, AttachmentType.SCOPE);
        }
        IAttachment attachment = IAttachment.getIAttachmentOrNull(scope);
        if (attachment == null) {
            return false;
        }
        ClientAttachmentIndex index = TACZClientAssetManager.INSTANCE.getAttachmentIndex(attachment.getAttachmentId(scope));
        if (index == null) {
            return false;
        }
        // 与 AttachmentRender 选择模型的方式一致：替换式变体决定镜片，叠加式变体与原配件任一为热成像即可
        ClientAttachmentIndex variant = TACZClientAssetManager.INSTANCE.getAttachmentVariantIndex(scope);
        if (variant != null && variant.hasModel()) {
            if (!variant.isOverlayVariant()) {
                return isThermal(variant);
            }
            if (isThermal(variant)) {
                return true;
            }
        }
        return isThermal(index);
    }

    private static boolean isThermal(ClientAttachmentIndex index) {
        ScopeLensConfig lens = index.getScopeLens();
        return index.isScope() && lens != null && lens.getVisionMode().isThermal();
    }

    /** 上游 ScopeThermalRenderer.wrap 的条件；实体类型规则见 {@link ThermalImagingConfigRead}（配置中的黑/白名单）。 */
    static boolean isHeatSource(Entity entity, Entity camera) {
        if (entity == camera || !entity.isEntityAlive() || entity.isInvisible()) {
            return false;
        }
        if (entity instanceof EntityPlayer && ((EntityPlayer) entity).isSpectator()) {
            return false;
        }
        return ThermalImagingConfigRead.isHeatSource(entity);
    }

    private static boolean renderMask(float partialTicks, MaskTarget target, int width, int height) {
        Minecraft mc = Minecraft.getMinecraft();
        SceneFramebuffer.Depth sceneDepth = SceneFramebuffer.depth();
        if (!sceneDepth.isPresent()) {
            return false;
        }
        VIEWPORT.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, VIEWPORT);
        if (VIEWPORT.get(0) != 0 || VIEWPORT.get(1) != 0 || VIEWPORT.get(2) != width || VIEWPORT.get(3) != height) {
            return false;
        }
        if (!ensureProgram()) {
            return false;
        }
        target.ensure(width, height);

        Entity camera = mc.getRenderViewEntity();
        List<Entity> heatSources = new ArrayList<>();
        RenderManager renderManager = mc.getRenderManager();
        Frustum frustum = new Frustum();
        double camX = renderManager.viewerPosX;
        double camY = renderManager.viewerPosY;
        double camZ = renderManager.viewerPosZ;
        frustum.setPosition(camX, camY, camZ);
        // 镜片区域剔除：上一帧没有热成像镜片（刚开始瞄准）时不剔除；镜片画面本身就只有镜片的范围
        float[] lens = previousLensRect == null || target == LENS ? null : ThermalLensCulling.expand(previousLensRect);
        Matrix4f viewProjection = lens == null ? null : currentViewProjection();
        Vector4f point = new Vector4f();
        for (Entity entity : mc.world.loadedEntityList) {
            if (!isHeatSource(entity, camera) || !renderManager.shouldRender(entity, frustum, camX, camY, camZ)) {
                continue;
            }
            if (viewProjection == null || entity.ignoreFrustumCheck || insideLens(entity, partialTicks, camX, camY, camZ, viewProjection, lens, point)) {
                heatSources.add(entity);
            }
        }

        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean polygonOffset = GL11.glIsEnabled(GL11.GL_POLYGON_OFFSET_FILL);
        float offsetFactor = GL11.glGetFloat(GL11.GL_POLYGON_OFFSET_FACTOR);
        float offsetUnits = GL11.glGetFloat(GL11.GL_POLYGON_OFFSET_UNITS);
        boolean stencil = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
        CLEAR_COLOR.clear();
        GL11.glGetFloat(GL11.GL_COLOR_CLEAR_VALUE, CLEAR_COLOR);

        int sceneFramebuffer = SceneFramebuffer.bound();
        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, target.framebuffer);
        // 借用场景深度：只做深度测试，不写入
        sceneDepth.attach(false);
        try {
            if (OpenGlHelper.glCheckFramebufferStatus(OpenGlHelper.GL_FRAMEBUFFER) != OpenGlHelper.GL_FRAMEBUFFER_COMPLETE) {
                return false;
            }
            GL11.glClearColor(0, 0, 0, 0);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
            if (heatSources.isEmpty()) {
                return true;
            }
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            GlStateManager.colorMask(true, true, true, true);
            GlStateManager.enableDepth();
            GlStateManager.depthFunc(GL11.GL_LEQUAL);
            GlStateManager.depthMask(false);
            GlStateManager.disableBlend();
            GlStateManager.enablePolygonOffset();
            GlStateManager.doPolygonOffset(DEPTH_BIAS_FACTOR, DEPTH_BIAS_UNITS);
            GL20.glUseProgram(program);
            GL20.glUniform1i(uSampler0, 0);
            renderManager.setRenderOutlines(true);
            try {
                for (Entity entity : heatSources) {
                    renderManager.renderEntityStatic(entity, partialTicks, false);
                }
            } finally {
                renderManager.setRenderOutlines(false);
            }
            return true;
        } finally {
            GL20.glUseProgram(previousProgram);
            OpenGlHelper.glFramebufferRenderbuffer(OpenGlHelper.GL_FRAMEBUFFER, OpenGlHelper.GL_DEPTH_ATTACHMENT,
                    OpenGlHelper.GL_RENDERBUFFER, 0);
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, sceneFramebuffer);
            GL11.glClearColor(CLEAR_COLOR.get(0), CLEAR_COLOR.get(1), CLEAR_COLOR.get(2), CLEAR_COLOR.get(3));
            GlStateManager.doPolygonOffset(offsetFactor, offsetUnits);
            if (polygonOffset) GlStateManager.enablePolygonOffset(); else GlStateManager.disablePolygonOffset();
            if (blend) GlStateManager.enableBlend(); else GlStateManager.disableBlend();
            GlStateManager.depthFunc(depthFunc);
            GlStateManager.depthMask(depthMask);
            if (depthTest) GlStateManager.enableDepth(); else GlStateManager.disableDepth();
            if (stencil) GL11.glEnable(GL11.GL_STENCIL_TEST);
        }
    }

    /** 世界渲染末尾的投影 × 视图矩阵（实体以相对相机的坐标绘制）。 */
    private static Matrix4f currentViewProjection() {
        MATRIX_BUFFER.clear();
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, MATRIX_BUFFER);
        MATRIX_BUFFER.rewind();
        Matrix4f projection = new Matrix4f().set(MATRIX_BUFFER);
        MATRIX_BUFFER.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MATRIX_BUFFER);
        MATRIX_BUFFER.rewind();
        return projection.mul(new Matrix4f().set(MATRIX_BUFFER));
    }

    private static boolean insideLens(Entity entity, float partialTicks, double camX, double camY, double camZ,
                                      Matrix4f viewProjection, float[] lens, Vector4f point) {
        AxisAlignedBB box = entity.getRenderBoundingBox();
        // 渲染位置是插值后的位置，碰撞箱是本 tick 的位置
        double offsetX = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks - entity.posX - camX;
        double offsetY = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks - entity.posY - camY;
        double offsetZ = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks - entity.posZ - camZ;
        double grow = ThermalLensCulling.BOX_GROW;
        return ThermalLensCulling.overlaps(viewProjection,
                box.minX + offsetX - grow, box.minY + offsetY - grow, box.minZ + offsetZ - grow,
                box.maxX + offsetX + grow, box.maxY + offsetY + grow, box.maxZ + offsetZ + grow,
                lens, point);
    }

    private static boolean ensureProgram() {
        if (program >= 0) {
            return true;
        }
        if (failed) {
            return false;
        }
        failed = true;
        try {
            program = ScopeLensRenderer.createProgram(SHADER_ROOT + "scope_thermal_mask.vsh", SHADER_ROOT + "scope_thermal_mask.fsh");
            uSampler0 = GL20.glGetUniformLocation(program, "Sampler0");
            failed = false;
            TACZLegacy.logger.info("Scope thermal mask shader ready");
            return true;
        } catch (Exception e) {
            program = -1;
            TACZLegacy.logger.error("Could not load scope thermal mask shader; thermal scopes will use the normal lens", e);
            return false;
        }
    }

    /** 一张遮罩纹理和它的帧缓冲 */
    private static final class MaskTarget {
        private int framebuffer = -1;
        private int texture = -1;
        private int width;
        private int height;

        private void ensure(int newWidth, int newHeight) {
            if (framebuffer < 0) {
                framebuffer = OpenGlHelper.glGenFramebuffers();
            }
            if (texture >= 0 && width == newWidth && height == newHeight) {
                return;
            }
            int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            if (texture < 0) {
                texture = GL11.glGenTextures();
            }
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, newWidth, newHeight, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
            int previousFramebuffer = GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING);
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, framebuffer);
            OpenGlHelper.glFramebufferTexture2D(OpenGlHelper.GL_FRAMEBUFFER, OpenGlHelper.GL_COLOR_ATTACHMENT0,
                    GL11.GL_TEXTURE_2D, texture, 0);
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, previousFramebuffer);
            width = newWidth;
            height = newHeight;
        }
    }
}
