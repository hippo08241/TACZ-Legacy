package com.tacz.legacy.client.resource.pojo.display.gun;

import com.google.gson.annotations.SerializedName;

import javax.annotation.Nullable;

/** 枪包中可供多把枪引用的开镜运动和 FOV 预设（assets/&lt;ns&gt;/ads_presets/*.json）。 */
public class AdsPreset {
    @Nullable
    @SerializedName("ads_path")
    private AdsPath path;
    @Nullable
    @SerializedName("ads_fov")
    private AdsFov fov;

    @Nullable
    public AdsPath getPath() {
        return path;
    }

    @Nullable
    public AdsFov getFov() {
        return fov;
    }
}
