package com.tacz.legacy.common.event

import com.tacz.legacy.common.config.CommonConfigValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GunSoundAngerHandlerTest {
    @Test
    fun `defaults match upstream config`() {
        val defaults = CommonConfigValues()
        assertTrue(defaults.enableGunSoundAnger)
        assertEquals(24, defaults.defaultGunSoundNeutralMobAngerDistance)
        assertEquals(32, defaults.defaultGunSoundHostileMobAngerDistance)
    }

    @Test
    fun `radius scales with fire multiplier and is capped at 64`() {
        assertEquals(24, GunSoundAngerHandler.cappedRadius(24, 1.0f))
        assertEquals(12, GunSoundAngerHandler.cappedRadius(24, 0.5f))
        assertEquals(40, GunSoundAngerHandler.cappedRadius(32, 1.25f))
        assertEquals(64, GunSoundAngerHandler.cappedRadius(32, 3.0f))
        assertEquals(0, GunSoundAngerHandler.cappedRadius(0, 2.0f))
    }
}
