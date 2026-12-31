package com.tacz.legacy.api.client.animation;

import java.util.Arrays;
import java.util.List;

/**
 * 动画的 {@code particle_effects} 通道：收集播放时经过的关键帧里的粒子请求。
 * 与声音通道相同，时间区间左开右闭，支持循环动画回到开头。
 */
public class ObjectAnimationParticleChannel {
    private final double[] keyframeTimeS;
    private final ParticleEffectData[] keyframeData;

    /** 两个数组长度相同且不为空，时间从小到大 */
    public ObjectAnimationParticleChannel(double[] keyframeTimeS, ParticleEffectData[] keyframeData) {
        this.keyframeTimeS = keyframeTimeS;
        this.keyframeData = keyframeData;
    }

    /** 把 (fromTimeS, toTimeS] 之间的请求放进 sink */
    public void collectParticles(double fromTimeS, double toTimeS, List<ParticleEffectData> sink) {
        if (fromTimeS == toTimeS) {
            return;
        }
        if (fromTimeS > toTimeS && fromTimeS <= getEndTimeS()) {
            // 循环回到开头：先收集 [0, to]，再收集 [from, end]
            collect(0, toTimeS, sink);
            toTimeS = getEndTimeS();
        }
        collect(fromTimeS, toTimeS, sink);
    }

    private void collect(double fromTimeS, double toTimeS, List<ParticleEffectData> sink) {
        int to = computeIndex(toTimeS, false);
        for (int i = computeIndex(fromTimeS, true) + 1; i <= to; i++) {
            sink.add(keyframeData[i]);
        }
    }

    public double getEndTimeS() {
        return keyframeTimeS[keyframeTimeS.length - 1];
    }

    private int computeIndex(double timeS, boolean open) {
        int index = Arrays.binarySearch(keyframeTimeS, timeS);
        if (index >= 0) {
            return open ? index - 1 : index;
        }
        return -index - 2;
    }
}
