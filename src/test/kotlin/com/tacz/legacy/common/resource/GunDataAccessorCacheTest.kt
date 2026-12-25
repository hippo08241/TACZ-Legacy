package com.tacz.legacy.common.resource

import net.minecraft.util.ResourceLocation
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class GunDataAccessorCacheTest {
    private lateinit var gameDir: File

    @Before
    fun setUp() {
        gameDir = Files.createTempDirectory("tacz-gundata-cache").toFile()
        TACZGunPackRuntimeRegistry.clearForTests()
        DefaultGunPackExporter.exportIfNeeded(gameDir)
    }

    @After
    fun tearDown() {
        TACZGunPackRuntimeRegistry.clearForTests()
        gameDir.deleteRecursively()
    }

    @Test
    fun `gun combat data is parsed once per snapshot and rebuilt after reload`() {
        val gunId = ResourceLocation("tacz", "ak47")
        val first = GunDataAccessor.getGunData(gunId)
        assertNotNull(first)
        assertSame(first, GunDataAccessor.getGunData(gunId))

        TACZGunPackRuntimeRegistry.reload(gameDir)
        val reloaded = GunDataAccessor.getGunData(gunId)
        assertNotNull(reloaded)
        assertNotSame(first, reloaded)
        assertSame(reloaded, GunDataAccessor.getGunData(gunId))
    }

    @Test
    fun `attachment melee data is cached per snapshot`() {
        val bayonetId = ResourceLocation("tacz", "bayonet_6h3")
        val first = GunDataAccessor.getAttachmentMeleeData(bayonetId)
        assertNotNull(first)
        assertSame(first, GunDataAccessor.getAttachmentMeleeData(bayonetId))
    }
}
