package com.tacz.legacy.client.model.bedrock;

import net.minecraft.client.renderer.BufferBuilder;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.annotation.Nullable;

/**
 * 基岩版模型的一个方块，坐标是所在骨骼内的像素（1/16 格）。
 * 一个枪包有几万个方块，所以顶点只存成一个数组。
 */
public class BedrockCube {
    /** 每个顶点：位置（格）、UV、法线 */
    private static final int VERTEX_SIZE = 8;

    private final float[] vertices;
    /** 不含 inflate 的最小角与尺寸 */
    private final float[] box;
    /** 方块自己的旋转；没有旋转时为 null */
    @Nullable
    private final Rotation rotation;

    protected BedrockCube(BedrockPolygon[] polygons, float x, float y, float z, float width, float height, float depth) {
        this(toVertices(polygons), new float[]{x, y, z, width, height, depth}, null);
    }

    private BedrockCube(float[] vertices, float[] box, @Nullable Rotation rotation) {
        this.vertices = vertices;
        this.box = box;
        this.rotation = rotation;
    }

    private static float[] toVertices(BedrockPolygon[] polygons) {
        float[] vertices = new float[polygons.length * 4 * VERTEX_SIZE];
        int i = 0;
        for (BedrockPolygon polygon : polygons) {
            for (BedrockVertex vertex : polygon.vertices) {
                vertices[i++] = vertex.pos.x() / 16.0F;
                vertices[i++] = vertex.pos.y() / 16.0F;
                vertices[i++] = vertex.pos.z() / 16.0F;
                vertices[i++] = vertex.u;
                vertices[i++] = vertex.v;
                vertices[i++] = polygon.normal.x();
                vertices[i++] = polygon.normal.y();
                vertices[i++] = polygon.normal.z();
            }
        }
        return vertices;
    }

    /** 把顶点写入已经以 POSITION_TEX_NORMAL 格式 begin 的缓冲 */
    public void compile(BufferBuilder buffer) {
        float[] v = this.vertices;
        for (int i = 0; i < v.length; i += VERTEX_SIZE) {
            buffer.pos(v[i], v[i + 1], v[i + 2]).tex(v[i + 3], v[i + 4]).normal(v[i + 5], v[i + 6], v[i + 7]).endVertex();
        }
    }

    /** 不含 inflate 的 8 个角（像素），用来计算在屏幕上的范围 */
    public Vector3f[] getCorners() {
        Vector3f[] corners = new Vector3f[8];
        for (int i = 0; i < corners.length; i++) {
            corners[i] = new Vector3f(
                    (i & 1) == 0 ? box[0] : box[0] + box[3],
                    (i & 2) == 0 ? box[1] : box[1] + box[4],
                    (i & 4) == 0 ? box[2] : box[2] + box[5]
            );
            if (rotation != null) {
                rotation.toMatrix(1.0F).transformPosition(corners[i]);
            }
        }
        return corners;
    }

    /**
     * 按支点（像素）与旋转角（弧度）转好的方块，效果与放进单独的 {@link BedrockPart} 绘制相同。
     * 方块自己的旋转不会变，直接算进所在骨骼的几何体，就不必每个方块单独绘制一次。
     */
    BedrockCube rotated(float pivotX, float pivotY, float pivotZ, float xRot, float yRot, float zRot) {
        Rotation newRotation = new Rotation(pivotX, pivotY, pivotZ, xRot, yRot, zRot);
        Matrix4f transform = newRotation.toMatrix(1.0F / 16.0F);
        float[] rotated = vertices.clone();
        Vector3f vector = new Vector3f();
        for (int i = 0; i < rotated.length; i += VERTEX_SIZE) {
            transform.transformPosition(vector.set(rotated[i], rotated[i + 1], rotated[i + 2]));
            rotated[i] = vector.x();
            rotated[i + 1] = vector.y();
            rotated[i + 2] = vector.z();
            transform.transformDirection(vector.set(rotated[i + 5], rotated[i + 6], rotated[i + 7]));
            rotated[i + 5] = vector.x();
            rotated[i + 6] = vector.y();
            rotated[i + 7] = vector.z();
        }
        return new BedrockCube(rotated, box, newRotation);
    }

    private static final class Rotation {
        private final float pivotX;
        private final float pivotY;
        private final float pivotZ;
        private final float xRot;
        private final float yRot;
        private final float zRot;

        private Rotation(float pivotX, float pivotY, float pivotZ, float xRot, float yRot, float zRot) {
            this.pivotX = pivotX;
            this.pivotY = pivotY;
            this.pivotZ = pivotZ;
            this.xRot = xRot;
            this.yRot = yRot;
            this.zRot = zRot;
        }

        /** 顺序与 {@link BedrockPart#translateAndRotateAndScale} 相同 */
        private Matrix4f toMatrix(float pivotScale) {
            return new Matrix4f().translate(pivotX * pivotScale, pivotY * pivotScale, pivotZ * pivotScale).rotateZ(zRot).rotateY(yRot).rotateX(xRot);
        }
    }
}
