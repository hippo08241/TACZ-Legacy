package com.tacz.legacy.client.model.bedrock;

import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nullable;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A bone/part in a Bedrock model hierarchy.
 * Adapted from upstream TACZ BedrockPart for 1.12.2 rendering
 * (GlStateManager + display lists instead of PoseStack + VertexConsumer).
 */
public class BedrockPart {
    private static final FloatBuffer MATRIX_BUFFER = GLAllocation.createDirectFloatBuffer(16);
    private static final Matrix4f ROTATION_MATRIX = new Matrix4f();
    /**
     * OpenGL 的矩阵栈只有 32 层，世界、生物和手已经用掉一部分，而有的模型骨骼一层套一层（PKM 的弹链有 26 层）。
     * 超出这个层数的部件把矩阵保存在 {@link #DEEP_POSES}，否则压栈失败，后面的部件和其他生物都会画错位置。
     */
    private static final int MAX_GL_NESTING = 14;
    private static final List<FloatBuffer> DEEP_POSES = new ArrayList<>();
    private static int nesting;

    @Nullable
    public final String name;
    public final List<BedrockCube> cubes = new ArrayList<>();
    public final List<BedrockPart> children = new ArrayList<>();
    public float x;
    public float y;
    public float z;
    public float xRot;
    public float yRot;
    public float zRot;
    public float offsetX;
    public float offsetY;
    public float offsetZ;
    public boolean visible = true;
    public boolean illuminated = false;
    public boolean mirror;
    /**
     * Used for animation rotation.
     */
    public Quaternionf additionalQuaternion = new Quaternionf(0, 0, 0, 1);
    public float xScale = 1;
    public float yScale = 1;
    public float zScale = 1;
    protected BedrockPart parent;
    private final CubeDisplayList cubeList = new CubeDisplayList();

    private float initRotX;
    private float initRotY;
    private float initRotZ;

    public BedrockPart(@Nullable String name) {
        this.name = name;
    }

    public void setPos(float x, float y, float z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public void render() {
        render(BedrockRenderMode.NORMAL, false);
    }

    public void render(BedrockRenderMode mode) {
        render(mode, false);
    }

    public void render(BedrockRenderMode mode, boolean inheritedIllumination) {
        if (!this.visible) {
            return;
        }
        if (this.cubes.isEmpty() && this.children.isEmpty()) {
            return;
        }

        boolean subtreeIlluminated = inheritedIllumination || illuminated;
        boolean renderSelf = mode != BedrockRenderMode.BLOOM || subtreeIlluminated;

        pushPose();
        this.translateAndRotateAndScale();

        boolean needsLightRestore = false;
        boolean shaded = false;
        float prevBrightnessX = 0;
        float prevBrightnessY = 0;
        if (subtreeIlluminated && !inheritedIllumination) {
            prevBrightnessX = OpenGlHelper.lastBrightnessX;
            prevBrightnessY = OpenGlHelper.lastBrightnessY;
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            shaded = beginUnshaded();
            needsLightRestore = true;
        }

        if (renderSelf) {
            this.drawCubes();
        }

        for (BedrockPart part : this.children) {
            part.render(mode, subtreeIlluminated);
        }

        if (needsLightRestore) {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, prevBrightnessX, prevBrightnessY);
            endUnshaded(shaded);
        }

        popPose();
    }

    /** 进入一个部件：保存当前矩阵 */
    protected static void pushPose() {
        int deep = nesting++ - MAX_GL_NESTING;
        if (deep < 0) {
            GlStateManager.pushMatrix();
            return;
        }
        while (DEEP_POSES.size() <= deep) {
            DEEP_POSES.add(GLAllocation.createDirectFloatBuffer(16));
        }
        GlStateManager.getFloat(GL11.GL_MODELVIEW_MATRIX, DEEP_POSES.get(deep));
    }

    /** 离开部件：恢复 {@link #pushPose} 保存的矩阵 */
    protected static void popPose() {
        int deep = --nesting - MAX_GL_NESTING;
        if (deep < 0) {
            GlStateManager.popMatrix();
        } else {
            GL11.glLoadMatrix(DEEP_POSES.get(deep));
        }
    }

    /** 绘制这个部件自己的方块（不含子部件），使用当前的矩阵、贴图和光照 */
    public final void drawCubes() {
        if (!this.cubes.isEmpty()) {
            this.cubeList.draw(this.cubes);
        }
    }

    /** 重新读取枪包前释放所有模型上传到显卡的几何体 */
    public static void releaseGeometry() {
        CubeDisplayList.releaseAll();
    }

    /** 发光部件不受方向光影响，始终是贴图原色（上游 UnshadedVertexConsumer）。返回之前是否开着光照 */
    protected static boolean beginUnshaded() {
        boolean shaded = GL11.glIsEnabled(GL11.GL_LIGHTING);
        if (shaded) {
            GlStateManager.disableLighting();
        }
        return shaded;
    }

    protected static void endUnshaded(boolean shaded) {
        if (shaded) {
            GlStateManager.enableLighting();
        }
    }

    public void translateAndRotateAndScale() {
        GlStateManager.translate(this.offsetX + this.x / 16.0F, this.offsetY + this.y / 16.0F, this.offsetZ + this.z / 16.0F);
        if (this.zRot != 0.0F) {
            GlStateManager.rotate((float) Math.toDegrees(this.zRot), 0, 0, 1);
        }
        if (this.yRot != 0.0F) {
            GlStateManager.rotate((float) Math.toDegrees(this.yRot), 0, 1, 0);
        }
        if (this.xRot != 0.0F) {
            GlStateManager.rotate((float) Math.toDegrees(this.xRot), 1, 0, 0);
        }
        applyQuaternion(additionalQuaternion);
        if (xScale != 1 || yScale != 1 || zScale != 1) {
            GlStateManager.scale(xScale, yScale, zScale);
        }
    }

    private static void applyQuaternion(Quaternionf q) {
        if (q.x == 0 && q.y == 0 && q.z == 0 && q.w == 1) {
            return;
        }
        MATRIX_BUFFER.clear();
        ROTATION_MATRIX.rotation(q).get(MATRIX_BUFFER);
        MATRIX_BUFFER.rewind();
        GL11.glMultMatrix(MATRIX_BUFFER);
    }

    public BedrockCube getRandomCube(Random random) {
        return this.cubes.get(random.nextInt(this.cubes.size()));
    }

    public boolean isEmpty() {
        return this.cubes.isEmpty();
    }

    public void setInitRotationAngle(float x, float y, float z) {
        this.initRotX = x;
        this.initRotY = y;
        this.initRotZ = z;
    }

    public float getInitRotX() {
        return initRotX;
    }

    public float getInitRotY() {
        return initRotY;
    }

    public float getInitRotZ() {
        return initRotZ;
    }

    public void addChild(BedrockPart model) {
        this.children.add(model);
    }

    public BedrockPart getParent() {
        return parent;
    }
}
