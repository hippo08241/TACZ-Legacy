package com.tacz.legacy.client.renderer.scope;

import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * 热成像遮罩的镜片区域剔除。遮罩只在镜片内被采样，所以屏幕上与镜片不相交的实体不必重绘，结果画面不变。
 * 本帧的镜片范围要到手部渲染才知道，遮罩在世界渲染末尾生成，因此使用上一帧的镜片范围并留出余量
 * （瞄准动画、后坐力、晃动在一帧内的移动）。镜片固定在屏幕上，转动视角不影响这个余量。
 */
final class ThermalLensCulling {
    /** 余量：镜片自身尺寸的 25% 加屏幕的 3%（每边）。 */
    static final float RELATIVE_MARGIN = 0.25f;
    static final float ABSOLUTE_MARGIN = 0.03f;
    /** 模型可能超出碰撞箱（手臂、尾巴等），每边放大的方块数。 */
    static final double BOX_GROW = 0.5;

    private ThermalLensCulling() {
    }

    /** 把 {minU, minV, maxU, maxV} 向四周扩展余量。 */
    static float[] expand(float[] lens) {
        float marginU = (lens[2] - lens[0]) * RELATIVE_MARGIN + ABSOLUTE_MARGIN;
        float marginV = (lens[3] - lens[1]) * RELATIVE_MARGIN + ABSOLUTE_MARGIN;
        return new float[]{lens[0] - marginU, lens[1] - marginV, lens[2] + marginU, lens[3] + marginV};
    }

    /** 两个屏幕范围的并集；{@code into} 为 null 时返回副本。 */
    static float[] union(float[] into, float[] bounds) {
        if (into == null) {
            return bounds.clone();
        }
        into[0] = Math.min(into[0], bounds[0]);
        into[1] = Math.min(into[1], bounds[1]);
        into[2] = Math.max(into[2], bounds[2]);
        into[3] = Math.max(into[3], bounds[3]);
        return into;
    }

    /**
     * 相对相机的方块范围投影到屏幕后是否与镜片范围相交。任一角在相机平面后方时无法可靠投影，按相交处理。
     *
     * @param viewProjection 投影矩阵 × 世界视图矩阵
     * @param lens           已扩展的镜片范围 {minU, minV, maxU, maxV}
     */
    static boolean overlaps(Matrix4f viewProjection, double minX, double minY, double minZ,
                            double maxX, double maxY, double maxZ, float[] lens, Vector4f point) {
        float minU = Float.POSITIVE_INFINITY;
        float minV = Float.POSITIVE_INFINITY;
        float maxU = Float.NEGATIVE_INFINITY;
        float maxV = Float.NEGATIVE_INFINITY;
        for (int corner = 0; corner < 8; corner++) {
            float x = (float) ((corner & 1) == 0 ? minX : maxX);
            float y = (float) ((corner & 2) == 0 ? minY : maxY);
            float z = (float) ((corner & 4) == 0 ? minZ : maxZ);
            point.set(x, y, z, 1.0f).mul(viewProjection);
            if (point.w <= 0.0001f || !Float.isFinite(point.w)) {
                return true;
            }
            float u = point.x / point.w * 0.5f + 0.5f;
            float v = point.y / point.w * 0.5f + 0.5f;
            minU = Math.min(minU, u);
            minV = Math.min(minV, v);
            maxU = Math.max(maxU, u);
            maxV = Math.max(maxV, v);
        }
        return maxU >= lens[0] && minU <= lens[2] && maxV >= lens[1] && minV <= lens[3];
    }
}
