package com.tacz.legacy.client.input

import com.tacz.legacy.client.input.ControllerGunInput.Button
import com.tacz.legacy.client.input.ControllerGunInput.State
import org.junit.Assert.assertEquals
import org.junit.Test

class ControllerGunInputTest {
    private val state = State(aiming = false, holdToAim = true, holdToCrawl = true, canCrawl = true, canReload = true, hasTarget = true)

    private fun handled(state: State, down: Boolean): Set<Button> =
        Button.values().filterTo(HashSet()) { ControllerGunInput.handles(it, down, state) }

    @Test
    fun `melee and zoom share a button and split on aiming`() {
        assertEquals(Button.values().toSet() - Button.ZOOM, handled(state, down = true))
        assertEquals(Button.values().toSet() - Button.MELEE, handled(state.copy(aiming = true), down = true))
    }

    @Test
    fun `releasing is only taken over by held inputs`() {
        assertEquals(setOf(Button.SHOOT, Button.AIM, Button.CRAWL), handled(state, down = false))
        assertEquals(setOf(Button.SHOOT), handled(state.copy(holdToAim = false, holdToCrawl = false), down = false))
    }

    @Test
    fun `unavailable actions leave the button to vanilla`() {
        val unavailable = state.copy(canCrawl = false, canReload = false, hasTarget = false)
        assertEquals(setOf(Button.SHOOT, Button.AIM, Button.MELEE, Button.FIRE_SELECT, Button.INSPECT), handled(unavailable, down = true))
    }
}
