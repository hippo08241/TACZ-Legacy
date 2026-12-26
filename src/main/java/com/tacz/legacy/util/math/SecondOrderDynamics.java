package com.tacz.legacy.util.math;

import com.tacz.legacy.common.foundation.GunTime;

/**
 * Port of upstream TACZ SecondOrderDynamics — a critically-damped spring system
 * that smoothly follows a target value.
 * <p>
 * 上游每个实例在后台线程里循环：每步 t = 0.05，步与步之间 sleep(6ms)，游戏暂停时不步进，
 * 因此平滑速度与帧率无关（约 167 步/秒）。这里不开线程，而是在每次 {@link #update(float)}
 * 时按经过的枪械时间（{@link GunTime}，暂停时不走）补齐相同数量的步数，效果一致且确定。
 */
public class SecondOrderDynamics {
    /** 上游后台线程两步之间的间隔 */
    static final long STEP_PERIOD_NANOS = 6_000_000L;
    private static final float STEP_T = 0.05f;
    /** 长时间未被调用（例如切到第三人称）后最多补 1 秒的步数；系统远在这之前就已收敛 */
    private static final int MAX_CATCH_UP_STEPS = (int) (1_000_000_000L / STEP_PERIOD_NANOS);

    private final float k1;
    private final float k2;
    private final float k3;

    private float py;
    private float pyd;
    private float px;
    private float target;
    private long lastStepNanos;
    private boolean started;

    /**
     * @param f  Natural frequency
     * @param z  Damping coefficient
     * @param r  Initial velocity
     * @param x0 Initial position
     */
    public SecondOrderDynamics(float f, float z, float r, float x0) {
        k1 = (float) (z / (Math.PI * f));
        k2 = (float) (1 / ((2 * Math.PI * f) * (2 * Math.PI * f)));
        k3 = (float) (r * z / (2 * Math.PI * f));

        py = px = x0;
        pyd = 0;
        target = x0;
    }

    /**
     * 设定新的目标值并返回当前平滑值（与上游相同：返回值反映到此刻为止的步进结果）。
     */
    public float update(float x) {
        return updateAt(x, GunTime.nowNanos());
    }

    /** 以给定时间点步进，便于测试。 */
    public float updateAt(float x, long nowNanos) {
        advanceTo(nowNanos);
        target = x;
        return get();
    }

    public float get() {
        // 修正罕见的 NAN 错误
        if (Float.isNaN(py)) py = 0;
        if (Float.isNaN(pyd)) pyd = 0;
        return py + STEP_T * pyd;
    }

    private void advanceTo(long nowNanos) {
        if (!started) {
            started = true;
            lastStepNanos = nowNanos;
            return;
        }
        long elapsed = nowNanos - lastStepNanos;
        if (elapsed < STEP_PERIOD_NANOS) {
            return;
        }
        long steps = elapsed / STEP_PERIOD_NANOS;
        if (steps > MAX_CATCH_UP_STEPS) {
            steps = MAX_CATCH_UP_STEPS;
            lastStepNanos = nowNanos;
        } else {
            lastStepNanos += steps * STEP_PERIOD_NANOS;
        }
        for (long i = 0; i < steps; i++) {
            step();
        }
    }

    private void step() {
        if (Float.isNaN(py)) py = 0;
        if (Float.isNaN(pyd)) pyd = 0;
        float xd = (target - px) / STEP_T;
        float y = py + STEP_T * pyd;
        pyd = pyd + STEP_T * (px + k3 * xd - py - k1 * pyd) / k2;
        px = target;
        py = y;
    }
}
