package com.tacz.legacy.client.resource;

import com.tacz.legacy.TACZLegacy;

import javax.annotation.Nullable;
import java.util.function.Supplier;

/**
 * 第一次使用时才读取的资源。可以由后台线程提前读取：渲染线程这时来取，会等它读完，不会读两次。
 * 读取失败时为 null，不再重试（重新读取枪包后会换成新的对象）。
 */
public final class LazyAsset<T> {
    private final String name;
    @Nullable
    private Supplier<T> loader;
    @Nullable
    private T value;
    private volatile boolean loaded;

    public LazyAsset(String name, Supplier<T> loader) {
        this.name = name;
        this.loader = loader;
    }

    @Nullable
    public T get() {
        if (!loaded) {
            load();
        }
        return value;
    }

    private synchronized void load() {
        if (loaded || loader == null) {
            return;
        }
        try {
            value = loader.get();
        } catch (RuntimeException e) {
            TACZLegacy.logger.warn("Failed to load {}: {}", name, e.toString());
        } finally {
            loader = null;
            loaded = true;
        }
    }

    public boolean isLoaded() {
        return loaded;
    }

    /** 已经读取时的结果，不会触发读取 */
    @Nullable
    public T getIfLoaded() {
        return loaded ? value : null;
    }
}
