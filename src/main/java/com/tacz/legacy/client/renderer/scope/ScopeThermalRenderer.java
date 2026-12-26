package com.tacz.legacy.client.renderer.scope;

import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.api.item.IAttachment;
import com.tacz.legacy.api.item.IGun;
import com.tacz.legacy.api.item.attachment.AttachmentType;
import com.tacz.legacy.client.gameplay.ClientAimingProgress;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.client.resource.index.ClientAttachmentIndex;
import com.tacz.legacy.client.resource.pojo.display.attachment.ScopeLensConfig;
import com.tacz.legacy.common.config.LegacyConfigManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL20;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * 热成像瞄具的目标遮罩（上游 1.2.0 ScopeThermalRenderer 的 1.12 版）。
 * <p>
 * 上游录制本帧实体的原始绘制；1.12 没有可包装的缓冲源，这里在世界渲染末尾用原版“发光描边”同样的方式
 * （{@code RenderManager#setRenderOutlines}）把热源实体再画一遍纯白剪影到遮罩纹理里。遮罩借用场景深度缓冲
 * （只读、带深度偏移），所以墙后的实体不会显示。描边模式不画名字、阴影、火焰和盔甲/手持物品层，
 * 因此遮罩只有身体轮廓。热源规则同上游默认标签：所有生物，盔甲架除外。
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
    private static int framebuffer = -1;
    private static int maskTexture = -1;
    private static int maskWidth;
    private static int maskHeight;
    private static boolean ready;
    private static int lastHeatSources;

    private ScopeThermalRenderer() {
    }

    /** 本帧遮罩是否可用；只在世界渲染后、本帧手部渲染期间有效。 */
    public static boolean isReady() {
        return ready && maskTexture >= 0;
    }

    public static int getMaskTexture() {
        return maskTexture;
    }

    public static int getLastHeatSources() {
        return lastHeatSources;
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            ready = false;
        }
    }

    @SubscribeEvent
    public static void onRenderWorldLast(RenderWorldLastEvent event) {
        ready = false;
        if (!enabled(event.getPartialTicks())) {
            return;
        }
        try {
            ready = renderMask(event.getPartialTicks());
        } catch (RuntimeException e) {
            failed = true;
            TACZLegacy.logger.error("Scope thermal mask failed; thermal scopes will use the normal lens", e);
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
        if (index == null || !index.isScope()) {
            return false;
        }
        ScopeLensConfig lens = index.getScopeLens();
        return lens != null && lens.getVisionMode().isThermal();
    }

    /** 上游 ThermalImagingHelper.isHeatSource 的默认规则（黑名单只有盔甲架，白名单为空）。 */
    static boolean isHeatSource(Entity entity, Entity camera) {
        if (!(entity instanceof EntityLivingBase) || entity instanceof EntityArmorStand) {
            return false;
        }
        if (entity == camera || !entity.isEntityAlive() || entity.isInvisible()) {
            return false;
        }
        return !(entity instanceof EntityPlayer) || !((EntityPlayer) entity).isSpectator();
    }

    private static boolean renderMask(float partialTicks) {
        Minecraft mc = Minecraft.getMinecraft();
        Framebuffer main = mc.getFramebuffer();
        if (main == null || !main.useDepth || main.depthBuffer < 0) {
            return false;
        }
        int width = main.framebufferWidth;
        int height = main.framebufferHeight;
        VIEWPORT.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, VIEWPORT);
        if (VIEWPORT.get(0) != 0 || VIEWPORT.get(1) != 0 || VIEWPORT.get(2) != width || VIEWPORT.get(3) != height) {
            return false;
        }
        if (!ensureProgram()) {
            return false;
        }
        ensureTarget(width, height);

        Entity camera = mc.getRenderViewEntity();
        List<Entity> heatSources = new ArrayList<>();
        RenderManager renderManager = mc.getRenderManager();
        Frustum frustum = new Frustum();
        double camX = renderManager.viewerPosX;
        double camY = renderManager.viewerPosY;
        double camZ = renderManager.viewerPosZ;
        frustum.setPosition(camX, camY, camZ);
        for (Entity entity : mc.world.loadedEntityList) {
            if (isHeatSource(entity, camera) && renderManager.shouldRender(entity, frustum, camX, camY, camZ)) {
                heatSources.add(entity);
            }
        }
        lastHeatSources = heatSources.size();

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

        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, framebuffer);
        // 借用场景深度：只做深度测试，不写入
        OpenGlHelper.glFramebufferRenderbuffer(OpenGlHelper.GL_FRAMEBUFFER, OpenGlHelper.GL_DEPTH_ATTACHMENT,
                OpenGlHelper.GL_RENDERBUFFER, main.depthBuffer);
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
            main.bindFramebuffer(false);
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

    private static void ensureTarget(int width, int height) {
        if (framebuffer < 0) {
            framebuffer = OpenGlHelper.glGenFramebuffers();
        }
        if (maskTexture >= 0 && maskWidth == width && maskHeight == height) {
            return;
        }
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        if (maskTexture < 0) {
            maskTexture = GL11.glGenTextures();
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, maskTexture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
        int previousFramebuffer = GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING);
        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, framebuffer);
        OpenGlHelper.glFramebufferTexture2D(OpenGlHelper.GL_FRAMEBUFFER, OpenGlHelper.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D, maskTexture, 0);
        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, previousFramebuffer);
        maskWidth = width;
        maskHeight = height;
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
}
