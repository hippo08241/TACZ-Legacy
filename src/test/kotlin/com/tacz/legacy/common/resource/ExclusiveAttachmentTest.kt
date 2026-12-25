package com.tacz.legacy.common.resource

import com.tacz.legacy.api.modifier.Modifier
import net.minecraft.util.ResourceLocation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ExclusiveAttachmentTest {
    private lateinit var gameDir: File

    @Before
    fun setUp() {
        gameDir = Files.createTempDirectory("tacz-exclusive").toFile()
        TACZGunPackRuntimeRegistry.clearForTests()
        DefaultGunPackExporter.exportIfNeeded(gameDir)
    }

    @After
    fun tearDown() {
        TACZGunPackRuntimeRegistry.clearForTests()
        gameDir.deleteRecursively()
    }

    @Test
    fun `gun exclusive attachment data replaces the attachment's own data for that gun only`() {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val scarH = ResourceLocation("tacz", "scar_h")
        val ak47 = ResourceLocation("tacz", "ak47")
        val scope = ResourceLocation("tacz", "scope_standard_8x")

        val own = snapshot.attachments.getValue(scope).data
        val onScar = snapshot.attachmentDataFor(scarH, scope)!!
        assertNotSame(own, onScar)
        // scar_h_data.json: "ads_addend": 0.04（配件自身为 0.09）
        assertEquals(0.04, (onScar.modifiers.getValue("ads").getValue() as Modifier).addend, 1e-9)
        assertEquals(0.09, (own.modifiers.getValue("ads").getValue() as Modifier).addend, 1e-9)
        assertSame(own, snapshot.attachmentDataFor(ak47, scope))
        assertSame(own, snapshot.attachmentDataFor(null, scope))
    }
}
