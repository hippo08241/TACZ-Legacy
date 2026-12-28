package com.tacz.legacy.client.sound

import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundConcurrencyLimiterTest {
    private class Handle(val name: String) {
        var active = true
        var stopped = false
    }

    private val shoot = ResourceLocation("tacz", "m4a1/m4a1_shoot")
    private val stopped = mutableListOf<String>()
    private val limiter = SoundConcurrencyLimiter<Handle>({ it.active && !it.stopped }, {
        it.stopped = true
        stopped += it.name
    })

    private fun play(entityId: Int, sound: ResourceLocation, limit: Int, name: String): Handle {
        limiter.beforePlay(entityId, sound, limit)
        return Handle(name).also { limiter.track(entityId, sound, it) }
    }

    @Test
    fun `oldest sound stops when the limit is reached`() {
        play(1, shoot, 2, "a")
        play(1, shoot, 2, "b")
        play(1, shoot, 2, "c")
        assertEquals(listOf("a"), stopped)
        play(1, shoot, 2, "d")
        assertEquals(listOf("a", "b"), stopped)
        assertEquals(2, limiter.size())
    }

    @Test
    fun `limit is per entity and per sound`() {
        play(1, shoot, 1, "a")
        play(2, shoot, 1, "b")
        play(1, ResourceLocation("tacz", "m4a1/m4a1_reload"), 1, "c")
        assertTrue(stopped.isEmpty())
        play(1, shoot, 1, "d")
        assertEquals(listOf("a"), stopped)
    }

    @Test
    fun `finished sounds do not count and are pruned`() {
        val a = play(1, shoot, 2, "a")
        play(1, shoot, 2, "b")
        a.active = false
        play(1, shoot, 2, "c")
        assertTrue(stopped.isEmpty())
        limiter.prune()
        assertEquals(2, limiter.size())
    }

    @Test
    fun `stopAll stops everything when leaving the world`() {
        play(1, shoot, 4, "a")
        play(2, shoot, 4, "b")
        limiter.stopAll()
        assertEquals(listOf("a", "b"), stopped.sorted())
        assertTrue(limiter.isEmpty)
    }
}
