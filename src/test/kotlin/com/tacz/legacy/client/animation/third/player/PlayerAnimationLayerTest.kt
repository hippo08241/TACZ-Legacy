package com.tacz.legacy.client.animation.third.player

import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerAnimationLayerTest {
    private val rifle = javaClass.getResourceAsStream("/assets/tacz/custom/tacz_default_gun/assets/tacz/player_animator/rifle_default.player_animation.json")!!
        .use(PlayerAnimationAssets::parse)
    private val layer = PlayerAnimationLayer()

    private fun tick(count: Int) = repeat(count) { layer.tick() }

    @Test
    fun `the same loop keeps running`() {
        layer.loop(rifle.getValue("hold_upper"))
        val first = layer.animation
        tick(30)
        layer.loop(rifle.getValue("hold_upper"))
        assertSame(first, layer.animation)
        layer.loop(rifle.getValue("walk_upper"))
        assertNotSame(first, layer.animation)
    }

    @Test
    fun `a one-shot animation is not interrupted and can be replayed after it ends`() {
        layer.once(rifle.getValue("reload_upper"))
        val first = layer.animation
        tick(5)
        layer.once(rifle.getValue("normal_fire_upper"))
        assertSame(first, layer.animation)
        tick(200)
        assertFalse(layer.isActive)
        layer.once(rifle.getValue("normal_fire_upper"))
        assertTrue(layer.animation is KeyframeAnimationPlayer && layer.animation !== first)
    }

    @Test
    fun `stopping fades out over 8 ticks`() {
        layer.loop(rifle.getValue("hold_upper"))
        tick(20)
        layer.stop()
        assertNull(layer.animation)
        assertTrue(layer.isActive)
        tick(9)
        assertFalse(layer.isActive)
        layer.stop()
        assertFalse(layer.isActive)
    }

    @Test
    fun `fades do not pile up when the player is not ticked`() {
        repeat(100) { layer.loop(rifle.getValue(if (it % 2 == 0) "hold_upper" else "walk_upper")) }
        assertTrue("${layer.size()}", layer.size() <= 8)
    }
}
