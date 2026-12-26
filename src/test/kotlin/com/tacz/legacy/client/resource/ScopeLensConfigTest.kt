package com.tacz.legacy.client.resource

import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializer
import com.tacz.legacy.client.resource.pojo.display.attachment.AttachmentDisplay
import com.tacz.legacy.client.resource.pojo.display.attachment.ScopeLensConfig
import com.tacz.legacy.client.resource.pojo.display.attachment.ScopeVisionMode
import com.tacz.legacy.client.resource.serialize.Vector3fSerializer
import net.minecraft.util.ResourceLocation
import org.joml.Vector3f
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

class ScopeLensConfigTest {
    private val gson = GsonBuilder()
        .registerTypeAdapter(ResourceLocation::class.java,
            JsonDeserializer<ResourceLocation> { json, _, _ -> ResourceLocation(json.asString) })
        .registerTypeAdapter(Vector3f::class.java, Vector3fSerializer())
        .create()

    private fun loadDisplay(name: String): AttachmentDisplay {
        val path = "assets/tacz/custom/tacz_default_gun/assets/tacz/display/attachments/${name}_display.json"
        val stream = javaClass.classLoader.getResourceAsStream(path)
        assertNotNull("missing $path", stream)
        val display = InputStreamReader(stream!!, StandardCharsets.UTF_8).use { gson.fromJson(it, AttachmentDisplay::class.java) }
        display.init()
        return display
    }

    @Test
    fun `missing scope_lens keeps upstream default optical lens`() {
        val display = gson.fromJson("{}", AttachmentDisplay::class.java)
        display.init()
        val lens = display.scopeLens
        assertEquals(0.05f, lens.distortion, 1e-6f)
        assertEquals(0.007f, lens.aberration, 1e-6f)
        assertEquals(0.35f, lens.edgeWidth, 1e-6f)
        assertEquals(1.0f, lens.vignetteStrength, 1e-6f)
        assertEquals(0.35f, lens.vignetteWidth, 1e-6f)
        assertEquals(0x70AEE8, lens.tint)
        assertEquals(ScopeVisionMode.NORMAL, lens.visionMode)
        // 1 + (c - 1) * 0.2
        val tint = lens.lensTint
        assertEquals(1 + (0x70 / 255f - 1) * 0.2f, tint[0], 1e-6f)
        assertEquals(1 + (0xAE / 255f - 1) * 0.2f, tint[1], 1e-6f)
        assertEquals(1 + (0xE8 / 255f - 1) * 0.2f, tint[2], 1e-6f)
    }

    @Test
    fun `pack thermal scope parses vision mode and per-scope values`() {
        val lens = loadDisplay("scope_xl50").scopeLens
        assertEquals(ScopeVisionMode.THERMAL_WHITE_HOT, lens.visionMode)
        assertTrue(lens.visionMode.isThermal)
        assertEquals(0f, lens.distortion, 1e-6f)
        assertEquals(0.15f, lens.vignetteWidth, 1e-6f)
        assertEquals(0x1F1F1F, lens.tint)
    }

    @Test
    fun `out of range values are clamped and bad colours fall back`() {
        val lens = gson.fromJson(
            """{"distortion": 5, "aberration": -1, "edge_width": 9, "vignette_strength": 3,
                "tint": "not-a-colour", "tint_strength": 4, "vision_gain": 0, "vision_noise": 1}""",
            ScopeLensConfig::class.java
        )
        lens.init()
        assertEquals(0.2f, lens.distortion, 1e-6f)
        assertEquals(0f, lens.aberration, 1e-6f)
        assertEquals(2f, lens.edgeWidth, 1e-6f)
        assertEquals(1f, lens.vignetteStrength, 1e-6f)
        assertEquals(1f, lens.tintStrength, 1e-6f)
        assertEquals(1f, lens.visionGain, 1e-6f)
        assertEquals(0.2f, lens.visionNoise, 1e-6f)
        // 上游：非法颜色回退白色
        assertEquals(0xFFFFFF, lens.tint)
        assertEquals(ScopeVisionMode.NORMAL, lens.visionMode)
    }
}
