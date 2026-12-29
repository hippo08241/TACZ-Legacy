package com.tacz.legacy.integration.optifine;

import java.lang.reflect.Field;

/**
 * OptiFine 光影包会把场景从太阳方向多画一遍来生成阴影（上游用 OculusCompat#isRenderShadow 判断）。
 * 那一遍里不能画枪口火焰和弹壳，也不能记录枪口位置：此时的视图矩阵属于太阳，不属于玩家。
 */
public final class OptifineCompat {
    /** 新旧两种包名：HD_U_F 之后 / 之前 */
    private static final String[] SHADERS_CLASSES = {"net.optifine.shaders.Shaders", "shadersmod.client.Shaders"};
    private static final Field SHADOW_PASS = findShadowPass(SHADERS_CLASSES, "isShadowPass");

    private OptifineCompat() {
    }

    public static boolean isRenderShadow() {
        return isTrue(SHADOW_PASS);
    }

    static boolean isTrue(Field field) {
        try {
            return field != null && field.getBoolean(null);
        } catch (IllegalAccessException e) {
            return false;
        }
    }

    static Field findShadowPass(String[] classNames, String fieldName) {
        for (String className : classNames) {
            try {
                Field field = Class.forName(className, false, OptifineCompat.class.getClassLoader()).getField(fieldName);
                if (field.getType() == boolean.class) {
                    return field;
                }
            } catch (ClassNotFoundException | NoSuchFieldException | LinkageError ignored) {
                // 没有安装 OptiFine，或是另一种包名的版本
            }
        }
        return null;
    }
}
