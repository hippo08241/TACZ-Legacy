package com.tacz.legacy.integration.optifine;

import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.client.util.SceneFramebuffer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraftforge.client.event.EntityViewRenderEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;

/**
 * 给 OptiFine 光影包的帧缓冲补上模板（上游 RenderHelper#enableItemEntityStencilTest 对 Oculus 的做法）：
 * 它只有深度纹理，瞄具的遮罩无处可写，镜片会整块盖住画面。
 * <p>
 * 把深度纹理换成深度模板格式会丢掉原有深度。上游在第一次开镜时替换，那一帧的场景深度会丢失；
 * 这里在每帧刚清屏、还没画任何东西时检查，因此没有损失。OptiFine 改变窗口大小或换光影包时会重建帧缓冲，届时再补一次。
 */
public final class OptifineShaderPack {
    /** 换格式失败的深度纹理，不再重试 */
    private static int rejectedTexture;

    private OptifineShaderPack() {
    }

    public static void registerIfPresent() {
        if (OptifineCompat.isPresent()) {
            MinecraftForge.EVENT_BUS.register(OptifineShaderPack.class);
        }
    }

    /** 清屏之后、绘制天空之前触发 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onCameraSetup(EntityViewRenderEvent.CameraSetup event) {
        if (!OptifineCompat.isShaderPackLoaded() || OptifineCompat.isRenderShadow() || SceneFramebuffer.isMainBound()) {
            return;
        }
        DeferredScopeLens.discard();
        if (!SceneFramebuffer.hasStencil()) {
            SceneFramebuffer.Depth depth = SceneFramebuffer.depth();
            addStencil(depth.isTexture() ? depth.getName() : 0);
        }
    }

    private static void addStencil(int depthTexture) {
        if (depthTexture == 0 || depthTexture == rejectedTexture) {
            return;
        }
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexture);
        try {
            int width = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
            int height = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
            // 与上游相同，只处理普通的整数深度
            if (GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL30.GL_TEXTURE_DEPTH_TYPE) != GL30.GL_UNSIGNED_NORMALIZED) {
                rejectedTexture = depthTexture;
                TACZLegacy.logger.warn("Shader pack uses a floating-point depth buffer; scopes are drawn without the see-through mask");
                return;
            }
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_DEPTH24_STENCIL8, width, height, 0,
                    GL30.GL_DEPTH_STENCIL, GL30.GL_UNSIGNED_INT_24_8, (ByteBuffer) null);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT, GL11.GL_TEXTURE_2D, depthTexture, 0);
            if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
                rejectedTexture = depthTexture;
                GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT, GL11.GL_TEXTURE_2D, 0, 0);
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL14.GL_DEPTH_COMPONENT24, width, height, 0,
                        GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, (ByteBuffer) null);
                GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, depthTexture, 0);
                TACZLegacy.logger.warn("Could not add a stencil buffer to the shader pack framebuffer; scopes are drawn without the see-through mask");
            } else {
                TACZLegacy.logger.info("Added a stencil buffer to the shader pack framebuffer ({}x{})", width, height);
            }
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
        }
        GlStateManager.depthMask(true);
        GL11.glClearStencil(0);
        GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_STENCIL_BUFFER_BIT);
    }
}
