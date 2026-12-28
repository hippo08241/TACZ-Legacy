package com.tacz.legacy.client.model.functional;

import com.tacz.legacy.client.model.IFunctionalRenderer;
import com.tacz.legacy.client.model.bedrock.BedrockModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;

/**
 * 瞄具里的弹着点预测框（上游 1.2.0 RangefinderImpactPredictionRender）：
 * 在定位组所在平面上，把方框竖直移动到世界视角下的弹着点位置。
 */
public class RangefinderImpactPredictionRender implements IFunctionalRenderer {
    private static final float MODEL_TEXT_SCALE = 2.0f / 300.0f;
    private static final float HALF_SIZE = 3.0f;
    private static final float LINE_WIDTH = 1.0f;
    /** 上游 VIEW_OFFSET_Z_LAYERING：略微拉近，避免与镜片重叠闪烁 */
    private static final float VIEW_OFFSET = 0.99975586f;
    private static final FloatBuffer MATRIX_BUFFER = BufferUtils.createFloatBuffer(16);

    private final BedrockModel bedrockModel;

    public RangefinderImpactPredictionRender(BedrockModel bedrockModel) {
        this.bedrockModel = bedrockModel;
    }

    @Override
    public void render(int light) {
        if (!BeamRenderer.getRenderContext().isFirstPerson() || !RangefinderManager.shouldRenderImpactPrediction()) {
            return;
        }
        Matrix4f pose = readMatrix(GL11.GL_MODELVIEW_MATRIX)
                .rotateZ((float) Math.PI)
                .scale(MODEL_TEXT_SCALE, -MODEL_TEXT_SCALE, -MODEL_TEXT_SCALE);
        bedrockModel.delegateRender(delegateLight -> {
            float yOffset = RangefinderManager.calibratedYOffset(pose, readMatrix(GL11.GL_PROJECTION_MATRIX));
            drawBox(new Matrix4f().scale(VIEW_OFFSET).mul(pose), yOffset);
        });
    }

    private static Matrix4f readMatrix(int name) {
        MATRIX_BUFFER.clear();
        GL11.glGetFloat(name, MATRIX_BUFFER);
        return new Matrix4f().set(MATRIX_BUFFER);
    }

    private static void drawBox(Matrix4f pose, float yOffset) {
        float half = HALF_SIZE * RangefinderManager.getImpactPredictionScale();
        float top = yOffset - half;
        float bottom = yOffset + half;
        float lightX = OpenGlHelper.lastBrightnessX;
        float lightY = OpenGlHelper.lastBrightnessY;

        GlStateManager.pushMatrix();
        MATRIX_BUFFER.clear();
        pose.get(MATRIX_BUFFER);
        GL11.glLoadMatrix(MATRIX_BUFFER);
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0f, 240.0f);
        GlStateManager.disableLighting();
        GlStateManager.disableCull();
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        Minecraft.getMinecraft().getTextureManager().bindTexture(BeamRenderer.LASER_BEAM_TEXTURE);

        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.getBuffer();
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_COLOR);
        quad(buffer, -half, top, half, top + LINE_WIDTH);
        quad(buffer, -half, bottom - LINE_WIDTH, half, bottom);
        quad(buffer, -half, top, -half + LINE_WIDTH, bottom);
        quad(buffer, half - LINE_WIDTH, top, half, bottom);
        tessellator.draw();

        GlStateManager.tryBlendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO
        );
        GlStateManager.enableCull();
        GlStateManager.enableLighting();
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lightX, lightY);
        GlStateManager.popMatrix();
    }

    private static void quad(BufferBuilder buffer, float minX, float minY, float maxX, float maxY) {
        int color = RangefinderManager.getImpactPredictionColor();
        int a = color >>> 24 & 0xFF;
        int r = color >>> 16 & 0xFF;
        int g = color >>> 8 & 0xFF;
        int b = color & 0xFF;
        buffer.pos(minX, minY, 0.0).tex(0.0, 0.0).color(r, g, b, a).endVertex();
        buffer.pos(minX, maxY, 0.0).tex(0.0, 1.0).color(r, g, b, a).endVertex();
        buffer.pos(maxX, maxY, 0.0).tex(1.0, 1.0).color(r, g, b, a).endVertex();
        buffer.pos(maxX, minY, 0.0).tex(1.0, 0.0).color(r, g, b, a).endVertex();
    }
}
