package com.tacz.legacy.client.resource

import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LazyAssetTest {
    @Test
    fun `loads once and only when asked`() {
        val loads = AtomicInteger()
        val asset = LazyAsset("test") { loads.incrementAndGet().toString() }
        assertFalse(asset.isLoaded)
        assertNull(asset.ifLoaded)
        assertEquals(0, loads.get())
        assertEquals("1", asset.get())
        assertEquals("1", asset.get())
        assertEquals("1", asset.ifLoaded)
        assertTrue(asset.isLoaded)
    }

    @Test
    fun `a failure becomes null and is not repeated`() {
        val loads = AtomicInteger()
        val asset = LazyAsset<String>("test") {
            loads.incrementAndGet()
            throw IllegalStateException("broken")
        }
        assertNull(asset.get())
        assertNull(asset.get())
        assertTrue(asset.isLoaded)
        assertEquals(1, loads.get())
    }

    @Test
    fun `threads that arrive while it is loading wait for the same object`() {
        val loads = AtomicInteger()
        val asset = LazyAsset("test") {
            Thread.sleep(50)
            loads.incrementAndGet()
            Any()
        }
        val start = CountDownLatch(1)
        val results = arrayOfNulls<Any>(4)
        val threads = results.indices.map { index ->
            thread {
                start.await()
                results[index] = asset.get()
            }
        }
        start.countDown()
        threads.forEach(Thread::join)
        assertEquals(1, loads.get())
        results.forEach { assertSame(results[0], it) }
    }
}
