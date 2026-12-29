package com.tacz.legacy.integration.shaderpack;

import java.lang.reflect.Field;

/** OptiFine 的光影状态：它没有公开接口，直接读 Shaders 类的公开静态字段。 */
final class OptifineShaders {
    /** 新旧两种包名：HD_U_F 之后 / 之前 */
    private static final String[] SHADERS_CLASSES = {"net.optifine.shaders.Shaders", "shadersmod.client.Shaders"};
    private static final Field SHADOW_PASS = findFlag(SHADERS_CLASSES, "isShadowPass");
    private static final Field SHADER_PACK_LOADED = findFlag(SHADERS_CLASSES, "shaderPackLoaded");

    private OptifineShaders() {
    }

    static boolean isPresent() {
        return SHADER_PACK_LOADED != null;
    }

    static boolean isShaderPackLoaded() {
        return isTrue(SHADER_PACK_LOADED);
    }

    static boolean isShadowPass() {
        return isTrue(SHADOW_PASS);
    }

    static boolean isTrue(Field field) {
        try {
            return field != null && field.getBoolean(null);
        } catch (IllegalAccessException e) {
            return false;
        }
    }

    static Field findFlag(String[] classNames, String fieldName) {
        for (String className : classNames) {
            try {
                Field field = Class.forName(className, false, OptifineShaders.class.getClassLoader()).getField(fieldName);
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
