package com.tacz.legacy.integration.shaderpack;

import com.tacz.legacy.TACZLegacy;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Iris 公开接口（IrisApi v0）的光影状态。1.12.2 上的移植版（例如 Demonica）保留了同样的类名。 */
final class IrisShaders {
    private static final String API_CLASS = "net.irisshaders.iris.api.v0.IrisApi";
    private static final Class<?> API = findApi(API_CLASS);
    private static Object instance;
    private static Method shaderPackInUse;
    private static Method renderingShadowPass;
    private static boolean failed;

    private IrisShaders() {
    }

    static boolean isPresent() {
        return API != null;
    }

    static boolean isShaderPackLoaded() {
        return ready() && call(shaderPackInUse);
    }

    static boolean isShadowPass() {
        return ready() && call(renderingShadowPass);
    }

    static Class<?> findApi(String className) {
        try {
            return Class.forName(className, false, IrisShaders.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError ignored) {
            return null;
        }
    }

    /** 首次渲染时才取接口实例，避免过早初始化对方的类 */
    private static boolean ready() {
        if (API == null || failed) {
            return false;
        }
        if (instance == null) {
            try {
                shaderPackInUse = API.getMethod("isShaderPackInUse");
                renderingShadowPass = API.getMethod("isRenderingShadowPass");
                instance = API.getMethod("getInstance").invoke(null);
            } catch (ReflectiveOperationException | LinkageError e) {
                fail(e);
            }
        }
        return instance != null;
    }

    private static boolean call(Method method) {
        try {
            return (Boolean) method.invoke(instance);
        } catch (IllegalAccessException | InvocationTargetException e) {
            fail(e);
            return false;
        }
    }

    private static void fail(Throwable e) {
        failed = true;
        instance = null;
        TACZLegacy.logger.warn("Could not read the shader pack state from the Iris API", e);
    }
}
