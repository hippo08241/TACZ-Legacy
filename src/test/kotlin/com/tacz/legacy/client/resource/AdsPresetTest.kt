package com.tacz.legacy.client.resource

import com.google.gson.Gson
import com.tacz.legacy.client.event.FirstPersonFovHooks
import com.tacz.legacy.client.event.FirstPersonRenderMatrices
import com.tacz.legacy.client.resource.pojo.display.gun.AdsCurve
import com.tacz.legacy.client.resource.pojo.display.gun.AdsPath
import com.tacz.legacy.client.resource.pojo.display.gun.AdsPreset
import org.joml.Matrix4f
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

class AdsPresetTest {
    private val gson = Gson()

    private fun loadPackPreset(name: String): AdsPreset {
        val path = "assets/tacz/custom/tacz_default_gun/assets/tacz/ads_presets/$name.json"
        val stream = javaClass.classLoader.getResourceAsStream(path)
        assertNotNull("missing $path", stream)
        return InputStreamReader(stream!!, StandardCharsets.UTF_8).use { gson.fromJson(it, AdsPreset::class.java) }
    }

    private fun curve(json: String): AdsCurve = gson.fromJson(json, AdsCurve::class.java)

    @Test
    fun `renew preset parses with comments and evaluates per-axis curves`() {
        val preset = loadPackPreset("renew")
        val path = preset.path
        assertNotNull(path)
        assertTrue(path!!.isValid)
        // x: ease_out_cubic 0..1
        assertEquals(0.875f, path.x(0.5f), 1e-5f)
        // y: smoothstep 0..0.85 — 终点提前到达
        val ty = 0.5f / 0.85f
        assertEquals(ty * ty * (3 - 2 * ty), path.y(0.5f), 1e-5f)
        assertEquals(1.0f, path.y(0.9f), 1e-6f)
        // z: ease_in_out_cubic 0.2..1 — 0.2 之前不动
        assertEquals(0.0f, path.z(0.1f), 1e-6f)
        // rotation: ease_out_sine
        assertEquals(Math.sin(Math.PI / 4).toFloat(), path.rotation(0.5f), 1e-5f)

        val fov = preset.fov
        assertNotNull(fov)
        assertNotNull(fov!!.model)
        assertNotNull(fov.world)
        assertTrue(fov.world!!.isSmooth)
        assertEquals(0.0f, fov.model!!.evaluate(0.2f), 1e-6f)
    }

    @Test
    fun `legacy preset is linear without clamping and uses ease in expo fov`() {
        val preset = loadPackPreset("legacy")
        val path = preset.path!!
        assertTrue(path.isValid)
        assertEquals(0.3f, path.x(0.3f), 1e-6f)
        // clamp=false：超出范围按线性外推
        assertEquals(1.2f, path.y(1.2f), 1e-6f)
        val world = preset.fov!!.world!!
        assertEquals(Math.pow(2.0, -5.0).toFloat(), world.evaluate(0.5f), 1e-6f)
    }

    @Test
    fun `camel case ease names are accepted as alternates`() {
        val c = curve("""{"ease": "easeOutCubic"}""")
        assertTrue(c.isValid)
        assertEquals(0.875f, c.evaluate(0.5f), 1e-5f)
    }

    @Test
    fun `invalid windows make path invalid`() {
        val bad = gson.fromJson(
            """{"x":{"start":0.6,"end":0.4},"y":{},"z":{},"rotation":{}}""",
            AdsPath::class.java,
        )
        assertFalse(bad.isValid)
        assertFalse(curve("""{"start":0,"end":1.5}""").isValid)
    }

    @Test
    fun `fov progress without curve uses ease in expo like upstream`() {
        assertEquals(Math.pow(2.0, -5.0).toFloat(), FirstPersonFovHooks.computeFovProgress(0.5f, null), 1e-6f)
        assertEquals(0.0f, FirstPersonFovHooks.computeFovProgress(0.0f, null), 1e-6f)
        assertEquals(1.0f, FirstPersonFovHooks.computeFovProgress(1.0f, null), 1e-6f)
        val linear = curve("""{"ease":"linear"}""")
        assertEquals(0.4f, FirstPersonFovHooks.computeFovProgress(0.4f, linear), 1e-6f)
    }

    @Test
    fun `item model fov blends from model fov to scope fov`() {
        // 上游：常驻 model_fov(60) → 开镜目标
        assertEquals(50.0f, FirstPersonFovHooks.blendItemModelFov(60.0f, 40.0f, 0.5f), 1e-6f)
        assertEquals(60.0f, FirstPersonFovHooks.resolveItemModelFovTarget(null, 0, null, 60.0f), 1e-6f)
    }

    @Test
    fun `ads path translation moves each axis to its own curve value`() {
        val path = loadPackPreset("renew").path!!
        val idle = Matrix4f().translation(0.0f, 0.0f, 0.0f)
        val aim = Matrix4f().translation(1.0f, 2.0f, 3.0f)
        val p = 0.5f
        val rotation = path.rotation(p)
        // 旋转插值后的位移：idle + (aim - idle) * rotation
        val transform = Matrix4f().translation(1.0f * rotation, 2.0f * rotation, 3.0f * rotation)
        FirstPersonRenderMatrices.applyAdsPathTranslation(transform, idle, aim, path, p, rotation, 1.0f)
        assertEquals(1.0f * path.x(p), transform.m30(), 1e-5f)
        assertEquals(2.0f * path.y(p), transform.m31(), 1e-5f)
        assertEquals(3.0f * path.z(p), transform.m32(), 1e-5f)

        val untouched = Matrix4f().translation(0.3f, 0.3f, 0.3f)
        FirstPersonRenderMatrices.applyAdsPathTranslation(untouched, idle, aim, null, p, rotation, 1.0f)
        assertEquals(0.3f, untouched.m31(), 1e-6f)
    }

    @Test
    fun `idle scope height adjust fades out with height progress`() {
        val m = Matrix4f().identity()
        FirstPersonRenderMatrices.applyIdleScopeHeightAdjust(m, 0.75f, 0.0f)
        assertEquals(0.75f / 16.0f, m.m31(), 1e-6f)
        val aimed = Matrix4f().identity()
        FirstPersonRenderMatrices.applyIdleScopeHeightAdjust(aimed, 0.75f, 1.0f)
        assertEquals(0.0f, aimed.m31(), 1e-6f)
    }

    @Test
    fun `missing fov channels stay null`() {
        val preset = gson.fromJson("""{"ads_fov":{"world":{"start":1,"end":0}}}""", AdsPreset::class.java)
        assertNull(preset.path)
        assertNull(preset.fov!!.world)
        assertNull(preset.fov!!.model)
    }
}
