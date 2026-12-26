package com.tacz.legacy.common.resource

import java.util.concurrent.ConcurrentHashMap

/**
 * 跟着运行时数据走的缓存：数据换了（/tacz reload、多人同步、断开连接恢复本地数据）就整体作废。
 * 用于每帧都会调用的物品提示等场景，相当于上游在资源加载时一次性算好的结果。
 */
internal class SnapshotScopedCache<K : Any, V : Any> {
    @Volatile
    private var holder: Pair<TACZRuntimeSnapshot, ConcurrentHashMap<K, V>>? = null

    fun get(snapshot: TACZRuntimeSnapshot, key: K, compute: () -> V): V {
        val current = holder?.takeIf { it.first === snapshot }?.second
            ?: ConcurrentHashMap<K, V>().also { holder = snapshot to it }
        return current.getOrPut(key, compute)
    }
}
