package com.tacz.legacy.client.resource.pojo.display.gun;

import com.google.gson.annotations.SerializedName;
import org.joml.Vector3f;

/**
 * 第三人称下把副手 / 快捷栏里的枪挂在身上（背上、腰间）时的摆放参数（与上游 LayerGunShow 一致）。
 * pos 以像素为单位，从脚底向上量；rotate 为欧拉角（度）；scale 为缩放。
 */
public class LayerGunShow {
    @SerializedName("pos")
    private Vector3f pos = new Vector3f(-2, 20, 4);

    @SerializedName("rotate")
    private Vector3f rotate = new Vector3f(0, 0, -30);

    @SerializedName("scale")
    private Vector3f scale = new Vector3f(0.6f, 0.6f, 0.6f);

    public Vector3f getPos() {
        return pos;
    }

    public Vector3f getRotate() {
        return rotate;
    }

    public Vector3f getScale() {
        return scale;
    }
}
