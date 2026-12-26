package com.tacz.legacy.common.resource

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class SnapshotScopedCacheTest {
    @After
    fun tearDown() {
        TACZGunPackRuntimeRegistry.clearForTests()
    }

    @Test
    fun `values are computed once per snapshot and dropped when the snapshot changes`() {
        val cache = SnapshotScopedCache<String, Int>()
        var computed = 0
        val first = TACZGunPackRuntimeRegistry.getSnapshot()
        assertEquals(1, cache.get(first, "a") { ++computed })
        assertEquals(1, cache.get(first, "a") { ++computed })
        assertEquals(1, computed)

        // 内容相同但是另一份数据（例如重载后）：重新计算
        val second = first.copy()
        assertEquals(2, cache.get(second, "a") { ++computed })
        assertEquals(2, computed)
    }
}
