package com.tacz.legacy.client.resource.pojo.display.attachment;

import com.google.gson.annotations.SerializedName;
import com.tacz.legacy.util.ColorHex;

/** 每个瞄具的镜片效果（上游 1.2.0 ScopeLensConfig）。未填写的字段保持默认光学镜片。 */
public class ScopeLensConfig {
    @SerializedName("distortion")
    private float distortion = 0.05f;
    @SerializedName("aberration")
    private float aberration = 0.007f;
    @SerializedName("edge_width")
    private float edgeWidth = 0.35f;
    @SerializedName("vignette_strength")
    private float vignetteStrength = 1.0f;
    @SerializedName("vignette_width")
    private float vignetteWidth = 0.35f;
    @SerializedName("tint")
    private String tint = "#70AEE8";
    @SerializedName("tint_strength")
    private float tintStrength = 0.2f;
    @SerializedName("vision_mode")
    private ScopeVisionMode visionMode = ScopeVisionMode.NORMAL;
    @SerializedName("vision_gain")
    private float visionGain = 3.0f;
    @SerializedName("vision_noise")
    private float visionNoise = 0.025f;

    private transient int tintColor = 0x70AEE8;

    public void init() {
        distortion = clamp(distortion, 0.05f, 0, 0.2f);
        aberration = clamp(aberration, 0.007f, 0, 0.03f);
        edgeWidth = clamp(edgeWidth, 0.35f, 0, 2);
        vignetteStrength = clamp(vignetteStrength, 1.0f, 0, 1);
        vignetteWidth = clamp(vignetteWidth, 0.35f, 0, 2);
        try {
            tintColor = ColorHex.colorTextToRgbInt(tint == null ? "#70AEE8" : tint);
        } catch (RuntimeException e) {
            tintColor = 0x70AEE8;
        }
        tintStrength = clamp(tintStrength, 0.2f, 0, 1);
        visionGain = clamp(visionGain, 3.0f, 1, 12);
        visionNoise = clamp(visionNoise, 0.025f, 0, 0.2f);
        if (visionMode == null) {
            visionMode = ScopeVisionMode.NORMAL;
        }
    }

    private static float clamp(float value, float fallback, float min, float max) {
        return Float.isFinite(value) ? Math.max(min, Math.min(max, value)) : fallback;
    }

    public float getDistortion() {
        return distortion;
    }

    public float getAberration() {
        return aberration;
    }

    public float getEdgeWidth() {
        return edgeWidth;
    }

    public float getVignetteStrength() {
        return vignetteStrength;
    }

    public float getVignetteWidth() {
        return vignetteWidth;
    }

    public int getTint() {
        return tintColor;
    }

    public float getTintStrength() {
        return tintStrength;
    }

    /** 上游：着色 = 1 + (tint - 1) * strength */
    public float[] getLensTint() {
        return new float[]{
                1 + (((tintColor >> 16) & 0xFF) / 255f - 1) * tintStrength,
                1 + (((tintColor >> 8) & 0xFF) / 255f - 1) * tintStrength,
                1 + ((tintColor & 0xFF) / 255f - 1) * tintStrength,
        };
    }

    public ScopeVisionMode getVisionMode() {
        return visionMode;
    }

    public float getVisionGain() {
        return visionGain;
    }

    public float getVisionNoise() {
        return visionNoise;
    }
}
