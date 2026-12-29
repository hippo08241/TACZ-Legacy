package com.tacz.legacy.integration

import org.junit.Assert.assertEquals
import org.junit.Test

class OptionalIntegrationTest {
    @Test
    fun `does nothing when the mod is missing`() {
        assertEquals(1, OptionalIntegration("missing") { false }.call(1) { error("must not run") })
    }

    @Test
    fun `an incompatible version is disabled after the first failure`() {
        var calls = 0
        val integration = OptionalIntegration("old") { true }
        repeat(2) {
            assertEquals("off", integration.call("off") { calls++; throw NoSuchMethodError("renamed") })
        }
        assertEquals(1, calls)
    }
}
