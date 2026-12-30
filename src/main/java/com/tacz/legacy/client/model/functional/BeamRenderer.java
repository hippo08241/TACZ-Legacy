package com.tacz.legacy.client.model.functional;

import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.api.item.IAttachment;
import com.tacz.legacy.api.item.IGun;
import com.tacz.legacy.client.model.bedrock.BedrockPart;
import com.tacz.legacy.client.resource.GunDisplayInstance;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.client.resource.index.ClientAttachmentIndex;
import com.tacz.legacy.client.resource.pojo.display.LaserConfig;
import com.tacz.legacy.common.config.LegacyConfigManager;
import com.tacz.legacy.common.resource.TACZGunPackPresentation;
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry;
import com.tacz.legacy.util.LaserColorUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.FloatBuffer;
import java.util.List;

/**
 * Immediate-mode Legacy renderer for gun-pack laser beams.
 *
 * Port of upstream TACZ BeamRenderer adapted to 1.12.2's GL/Tessellator path.
 */
public final class BeamRenderer {
    public static final ResourceLocation LASER_BEAM_TEXTURE = new ResourceLocation(TACZLegacy.MOD_ID, "textures/entity/beam.png");
    private static final LaserConfig DEFAULT_LASER_CONFIG = new LaserConfig();
    private static final float VIEW_OFFSET_SCALE = 0.99975586F;
    private static final FloatBuffer MODEL_VIEW_BUFFER = BufferUtils.createFloatBuffer(16);
    private static final ThreadLocal<RenderContext> CURRENT_CONTEXT = ThreadLocal.withInitial(() -> RenderContext.NONE);

    private BeamRenderer() {
    }

    public enum RenderContext {
        NONE(false, false),
        FIRST_PERSON(true, true),
        THIRD_PERSON_RIGHT_HAND(true, false);

        private final boolean renderBeam;
        private final boolean firstPerson;

        RenderContext(boolean renderBeam, boolean firstPerson) {
            this.renderBeam = renderBeam;
            this.firstPerson = firstPerson;
        }

        public boolean shouldRenderBeam() {
            return renderBeam;
        }

        public boolean isFirstPerson() {
            return firstPerson;
        }
    }

    @Nonnull
    public static RenderContext pushRenderContext(@Nullable RenderContext context) {
        RenderContext previous = CURRENT_CONTEXT.get();
        CURRENT_CONTEXT.set(context == null ? RenderContext.NONE : context);
        return previous;
    }

    public static void popRenderContext(@Nullable RenderContext previous) {
        CURRENT_CONTEXT.set(previous == null ? RenderContext.NONE : previous);
    }

    @Nonnull
    public static RenderContext getRenderContext() {
        return CURRENT_CONTEXT.get();
    }

    public static void renderLaserBeam(@Nullable ItemStack stack, @Nonnull List<BedrockPart> path) {
        RenderContext context = CURRENT_CONTEXT.get();
        if (stack == null || stack.isEmpty() || path.isEmpty() || !context.shouldRenderBeam()) {
            return;
        }

        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null) {
            return;
        }

        LaserConfig laserConfig = getLaserConfig(stack);
        float length = context.isFirstPerson() ? laserConfig.getLength() : laserConfig.getLengthThird();
        float width = context.isFirstPerson() ? laserConfig.getWidth() : laserConfig.getWidthThird();
        if (length <= 0.0f || width <= 0.0f) {
            return;
        }

        int color = LaserColorUtil.getLaserColor(stack, laserConfig) & 0xFFFFFF;
        int red = (color >> 16) & 0xFF;
        int green = (color >> 8) & 0xFF;
        int blue = color & 0xFF;
        boolean fadeOut = LegacyConfigManager.isLaserFadeOutEnabledForJava();

        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        float previousBrightnessX = OpenGlHelper.lastBrightnessX;
        float previousBrightnessY = OpenGlHelper.lastBrightnessY;

        GlStateManager.pushMatrix();
        try {
            for (BedrockPart bedrockPart : path) {
                bedrockPart.translateAndRotateAndScale();
            }

            applyViewOffset();

            minecraft.getTextureManager().bindTexture(LASER_BEAM_TEXTURE);
            GlStateManager.disableLighting();
            GlStateManager.disableCull();
            GlStateManager.enableBlend();
            // 1.12 默认是 GL_FLAT：整个四边形取最后一个顶点的颜色，而它的透明度是 0，光束会完全看不见
            GlStateManager.shadeModel(GL11.GL_SMOOTH);
            GlStateManager.tryBlendFuncSeparate(
                    GlStateManager.SourceFactor.SRC_ALPHA,
                    GlStateManager.DestFactor.ONE,
                    GlStateManager.SourceFactor.ONE,
                    GlStateManager.DestFactor.ZERO
            );
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0f, 240.0f);

            Tessellator tessellator = Tessellator.getInstance();
            BufferBuilder buffer = tessellator.getBuffer();
            buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_COLOR);
            stringVertex(-length, width, buffer, red, green, blue, fadeOut);
            tessellator.draw();

        } finally {
            GlStateManager.shadeModel(GL11.GL_FLAT);
            GlStateManager.bindTexture(previousTexture);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, previousBrightnessX, previousBrightnessY);
            GlStateManager.tryBlendFuncSeparate(
                    GlStateManager.SourceFactor.SRC_ALPHA,
                    GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ONE,
                    GlStateManager.DestFactor.ZERO
            );
            GlStateManager.enableCull();
            GlStateManager.enableLighting();
            GlStateManager.popMatrix();
        }
    }

    /** 上游 VIEW_OFFSET_Z_LAYERING：整个视图以相机为中心略微缩小，光束不会被共面的枪体挡住 */
    private static void applyViewOffset() {
        MODEL_VIEW_BUFFER.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MODEL_VIEW_BUFFER);
        MODEL_VIEW_BUFFER.rewind();
        GlStateManager.loadIdentity();
        GlStateManager.scale(VIEW_OFFSET_SCALE, VIEW_OFFSET_SCALE, VIEW_OFFSET_SCALE);
        GlStateManager.multMatrix(MODEL_VIEW_BUFFER);
    }

    private static LaserConfig getLaserConfig(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return DEFAULT_LASER_CONFIG;
        }

        if (stack.getItem() instanceof IAttachment) {
            IAttachment attachment = (IAttachment) stack.getItem();
            ClientAttachmentIndex index = TACZClientAssetManager.INSTANCE.getAttachmentIndex(attachment.getAttachmentId(stack));
            return index != null && index.getLaserConfig() != null ? index.getLaserConfig() : DEFAULT_LASER_CONFIG;
        }

        if (stack.getItem() instanceof IGun) {
            IGun gun = (IGun) stack.getItem();
                ResourceLocation displayId = TACZGunPackPresentation.INSTANCE.resolveGunDisplayId(
                        TACZGunPackRuntimeRegistry.currentSnapshotForJava(),
                    gun.getGunId(stack)
            );
            if (displayId == null) {
                return DEFAULT_LASER_CONFIG;
            }
            GunDisplayInstance displayInstance = TACZClientAssetManager.INSTANCE.getGunDisplayInstance(displayId);
            return displayInstance != null && displayInstance.getLaserConfig() != null ? displayInstance.getLaserConfig() : DEFAULT_LASER_CONFIG;
        }

        return DEFAULT_LASER_CONFIG;
    }

    private static void stringVertex(float z, float width, BufferBuilder buffer, int r, int g, int b, boolean fadeOut) {
        float halfWidth = width / 2.0f;
        int endAlpha = fadeOut ? 0 : 255;

        buffer.pos(-halfWidth, -halfWidth, 0).tex(0, 0).color(r, g, b, 255).endVertex();
        buffer.pos(-halfWidth, halfWidth, 0).tex(0, 1).color(r, g, b, 255).endVertex();
        buffer.pos(-halfWidth, halfWidth, z).tex(1, 1).color(r, g, b, endAlpha).endVertex();
        buffer.pos(-halfWidth, -halfWidth, z).tex(1, 0).color(r, g, b, endAlpha).endVertex();

        buffer.pos(-halfWidth, halfWidth, 0).tex(0, 0).color(r, g, b, 255).endVertex();
        buffer.pos(halfWidth, halfWidth, 0).tex(0, 1).color(r, g, b, 255).endVertex();
        buffer.pos(halfWidth, halfWidth, z).tex(1, 1).color(r, g, b, endAlpha).endVertex();
        buffer.pos(-halfWidth, halfWidth, z).tex(1, 0).color(r, g, b, endAlpha).endVertex();

        buffer.pos(halfWidth, halfWidth, 0).tex(0, 0).color(r, g, b, 255).endVertex();
        buffer.pos(halfWidth, -halfWidth, 0).tex(0, 1).color(r, g, b, 255).endVertex();
        buffer.pos(halfWidth, -halfWidth, z).tex(1, 1).color(r, g, b, endAlpha).endVertex();
        buffer.pos(halfWidth, halfWidth, z).tex(1, 0).color(r, g, b, endAlpha).endVertex();

        buffer.pos(halfWidth, -halfWidth, 0).tex(0, 0).color(r, g, b, 255).endVertex();
        buffer.pos(-halfWidth, -halfWidth, 0).tex(0, 1).color(r, g, b, 255).endVertex();
        buffer.pos(-halfWidth, -halfWidth, z).tex(1, 1).color(r, g, b, endAlpha).endVertex();
        buffer.pos(halfWidth, -halfWidth, z).tex(1, 0).color(r, g, b, endAlpha).endVertex();
    }
}