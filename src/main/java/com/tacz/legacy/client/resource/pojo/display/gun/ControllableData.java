package com.tacz.legacy.client.resource.pojo.display.gun;

import com.google.gson.annotations.SerializedName;
import com.tacz.legacy.api.item.gun.FireMode;

/** 开火时手柄震动的强度与时长（上游 ControllableData） */
public class ControllableData {
    @SerializedName("low_frequency")
    private float lowFrequency = 0.25f;
    @SerializedName("high_frequency")
    private float highFrequency = 0.5f;
    @SerializedName("time")
    private int timeInMs = 80;

    /** 枪包没有填写该开火模式时使用的数值 */
    public static ControllableData defaultFor(FireMode fireMode) {
        ControllableData data = new ControllableData();
        boolean auto = fireMode == FireMode.AUTO;
        data.lowFrequency = auto ? 0.15f : 0.25f;
        data.highFrequency = auto ? 0.25f : 0.5f;
        data.timeInMs = auto ? 80 : 100;
        return data;
    }

    public float getLowFrequency() {
        return lowFrequency;
    }

    public float getHighFrequency() {
        return highFrequency;
    }

    public int getTimeInMs() {
        return timeInMs;
    }
}
