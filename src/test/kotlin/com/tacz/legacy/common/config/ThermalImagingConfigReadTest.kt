package com.tacz.legacy.common.config

import net.minecraft.util.ResourceLocation
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThermalImagingConfigReadTest {
    private val defaults = ClientConfigValues()

    @After
    fun restoreDefaults() {
        ThermalImagingConfigRead.reload(defaults.scopeThermalBlacklist, defaults.scopeThermalWhitelist)
    }

    @Test
    fun `defaults match upstream tags - living entities except armor stands`() {
        ThermalImagingConfigRead.reload(defaults.scopeThermalBlacklist, defaults.scopeThermalWhitelist)
        assertTrue(ThermalImagingConfigRead.isHeatSourceType(ResourceLocation("minecraft", "zombie"), living = true))
        assertTrue(ThermalImagingConfigRead.isHeatSourceType(ResourceLocation("minecraft", "player"), living = true))
        assertFalse(ThermalImagingConfigRead.isHeatSourceType(ResourceLocation("minecraft", "armor_stand"), living = true))
        assertFalse(ThermalImagingConfigRead.isHeatSourceType(ResourceLocation("minecraft", "minecart"), living = false))
        // 등록 이름이 없는 생물도 기본으로 열원
        assertTrue(ThermalImagingConfigRead.isHeatSourceType(null, living = true))
    }

    @Test
    fun `whitelist adds non-living entities and blacklist wins`() {
        ThermalImagingConfigRead.reload(
            blacklist = listOf("minecraft:player", " Minecraft:Furnace_Minecart ", ""),
            whitelist = listOf("minecraft:minecart", "minecraft:furnace_minecart", "not a valid id!"),
        )
        assertTrue(ThermalImagingConfigRead.isHeatSourceType(ResourceLocation("minecraft", "minecart"), living = false))
        assertFalse(ThermalImagingConfigRead.isHeatSourceType(ResourceLocation("minecraft", "furnace_minecart"), living = false))
        assertFalse(ThermalImagingConfigRead.isHeatSourceType(ResourceLocation("minecraft", "player"), living = true))
        // 사용자가 블랙리스트를 바꾸면 갑옷 거치대 기본값도 바뀜
        assertTrue(ThermalImagingConfigRead.isHeatSourceType(ResourceLocation("minecraft", "armor_stand"), living = true))
    }
}
