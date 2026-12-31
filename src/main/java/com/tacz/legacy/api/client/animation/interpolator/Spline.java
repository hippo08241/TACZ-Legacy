package com.tacz.legacy.api.client.animation.interpolator;

import com.tacz.legacy.api.client.animation.AnimationChannelContent;

/**
 * glTF 的 CUBICSPLINE。每个关键帧依次存放入切线、数值、出切线，长度是数值的三倍（位移和缩放 9，旋转 12）。
 * 上游没有实现（总是返回不旋转的四元数）。
 */
public class Spline implements Interpolator {
    private AnimationChannelContent content;

    @Override
    public void compile(AnimationChannelContent content) {
        this.content = content;
    }

    @Override
    public float[] interpolate(int indexFrom, int indexTo, float alpha) {
        float[] from = content.values[indexFrom];
        float[] to = content.values[indexTo];
        int size = from.length / 3;
        // 切线的单位是每秒，要乘上两个关键帧之间的时间；只有一个关键帧时为 0，结果就是它的数值
        float duration = content.keyframeTimeS[indexTo] - content.keyframeTimeS[indexFrom];
        float t2 = alpha * alpha;
        float t3 = t2 * alpha;
        float[] result = new float[size];
        for (int i = 0; i < size; i++) {
            float value = from[size + i];
            float outTangent = from[2 * size + i];
            float inTangent = to[i];
            float nextValue = to[size + i];
            result[i] = (2 * t3 - 3 * t2 + 1) * value
                    + (t3 - 2 * t2 + alpha) * duration * outTangent
                    + (3 * t2 - 2 * t3) * nextValue
                    + (t3 - t2) * duration * inTangent;
        }
        if (size == 4) {
            normalize(result);
        }
        return result;
    }

    private static void normalize(float[] quaternion) {
        float length = 0;
        for (float component : quaternion) {
            length += component * component;
        }
        if (length < 1.0E-12f) {
            quaternion[3] = 1;
            return;
        }
        length = (float) Math.sqrt(length);
        for (int i = 0; i < 4; i++) {
            quaternion[i] /= length;
        }
    }

    @Override
    public Spline clone() {
        try {
            return (Spline) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeException(e);
        }
    }
}
