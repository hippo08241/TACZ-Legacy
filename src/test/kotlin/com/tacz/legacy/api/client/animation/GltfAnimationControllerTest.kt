package com.tacz.legacy.api.client.animation

import com.tacz.legacy.api.client.animation.interpolator.SLerp
import com.tacz.legacy.client.resource.gltf.GltfAnimationParser
import com.tacz.legacy.util.math.MathUtil
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

class GltfAnimationControllerTest {
    @Test
    fun `gltf translation channels are converted into legacy listener space`() {
        val times = floatArrayOf(0f, 1f)
        val translations = floatArrayOf(
            1f, 2f, 3f,
            5f, 7f, 9f,
        )
        val gltf = buildInlineGltf(
            times = times,
            values = translations,
            valueType = "VEC3",
            path = "translation",
            nodeTranslation = floatArrayOf(1f, 2f, 3f),
        )
        val parsed = GltfAnimationParser.parse(gltf, null)

        assertEquals(1, parsed.animations.size)
        assertEquals(1, parsed.animations.first().channels.size)

        val controller = Animations.createControllerFromGltf(parsed, object : AnimationListenerSupplier {
            override fun supplyListeners(nodeName: String, type: ObjectAnimationChannel.ChannelType): AnimationListener? {
                if (nodeName != "root" || type != ObjectAnimationChannel.ChannelType.TRANSLATION) {
                    return null
                }
                return object : AnimationListener {
                    override fun update(values: FloatArray, blend: Boolean) = Unit

                    override fun initialValue(): FloatArray = floatArrayOf(0.25f, -0.5f, 0.75f)

                    override fun getType(): ObjectAnimationChannel.ChannelType = ObjectAnimationChannel.ChannelType.TRANSLATION
                }
            }
        })

        val prototypesField = AnimationController::class.java.getDeclaredField("prototypes")
        prototypesField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val prototypes = prototypesField.get(controller) as Map<String, ObjectAnimation>
        val animation = prototypes["test_anim"]
        assertNotNull(animation)
        val channel = animation!!.channels["root"]!!.single()

        assertArrayEquals(floatArrayOf(-1.25f, 1.5f, 2.25f), channel.content.values[0], 1.0e-6f)
        assertArrayEquals(floatArrayOf(-5.25f, 6.5f, 8.25f), channel.content.values[1], 1.0e-6f)
    }

    @Test
    fun `gltf rotation channels use slerp and legacy quaternion remap`() {
        val times = floatArrayOf(0f, 1f)
        val rawRotationA = MathUtil.toQuaternion((Math.PI / 6).toFloat(), (Math.PI / 8).toFloat(), (-Math.PI / 10).toFloat())
        val rawRotationB = MathUtil.toQuaternion((-Math.PI / 3).toFloat(), (Math.PI / 5).toFloat(), (Math.PI / 7).toFloat())
        val rotations = floatArrayOf(*rawRotationA, *rawRotationB)
        val gltf = buildInlineGltf(times, rotations, "VEC4", "rotation")
        val parsed = GltfAnimationParser.parse(gltf, null)

        val listenerInitial = MathUtil.toQuaternion((-Math.PI / 9).toFloat(), (Math.PI / 11).toFloat(), (Math.PI / 13).toFloat())

        val controller = Animations.createControllerFromGltf(parsed, object : AnimationListenerSupplier {
            override fun supplyListeners(nodeName: String, type: ObjectAnimationChannel.ChannelType): AnimationListener? {
                if (nodeName != "root" || type != ObjectAnimationChannel.ChannelType.ROTATION) {
                    return null
                }
                return object : AnimationListener {
                    override fun update(values: FloatArray, blend: Boolean) = Unit

                    override fun initialValue(): FloatArray = listenerInitial.copyOf()

                    override fun getType(): ObjectAnimationChannel.ChannelType = ObjectAnimationChannel.ChannelType.ROTATION
                }
            }
        })

        val prototypesField = AnimationController::class.java.getDeclaredField("prototypes")
        prototypesField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val prototypes = prototypesField.get(controller) as Map<String, ObjectAnimation>
        val animation = prototypes["test_anim"]
        assertNotNull(animation)
        val channel = animation!!.channels["root"]!!.single()

        assertTrue(channel.interpolator is SLerp)

        val inverseInitial = MathUtil.inverseQuaternion(listenerInitial)
        val expectedA = expectedLegacyRotation(rawRotationA, inverseInitial)
        val expectedB = expectedLegacyRotation(rawRotationB, inverseInitial)
        assertArrayEquals(expectedA, channel.content.values[0], 1.0e-6f)
        assertArrayEquals(expectedB, channel.content.values[1], 1.0e-6f)

        val midpoint = channel.getResult(0.5f)
        assertArrayEquals(MathUtil.slerp(expectedA, expectedB, 0.5f), midpoint, 1.0e-6f)
    }

    @Test
    fun `cubic spline translations follow the tangents`() {
        val initial = floatArrayOf(0.25f, -0.5f, 0.75f)
        val start = floatArrayOf(1f, 2f, 3f)
        val end = floatArrayOf(5f, 7f, 9f)
        val duration = 2f
        val straight = FloatArray(3) { (end[it] - start[it]) / duration }
        val none = FloatArray(3)
        fun channel(tangent: FloatArray) = splineChannel(
            floatArrayOf(0f, duration), none + start + tangent + tangent + end + none, "VEC3", ObjectAnimationChannel.ChannelType.TRANSLATION, initial,
        )
        // 与普通关键帧相同的坐标转换
        val from = floatArrayOf(-1.25f, 1.5f, 2.25f)
        val to = floatArrayOf(-5.25f, 6.5f, 8.25f)
        fun between(part: Float) = FloatArray(3) { from[it] + (to[it] - from[it]) * part }

        val line = channel(straight)
        assertArrayEquals(from, line.getResult(0f), 1.0e-5f)
        assertArrayEquals("tangents along the line give a straight move", between(0.25f), line.getResult(0.5f), 1.0e-5f)
        assertArrayEquals(to, line.getResult(5f), 1.0e-5f)

        val eased = channel(none)
        assertArrayEquals(between(0.5f), eased.getResult(1f), 1.0e-5f)
        assertArrayEquals("flat tangents start slowly", between(0.15625f), eased.getResult(0.5f), 1.0e-5f)
    }

    @Test
    fun `cubic spline rotations match converting the interpolated value`() {
        val a = MathUtil.toQuaternion(0.5f, 0.3f, -0.3f)
        val b = MathUtil.toQuaternion(-0.9f, 0.6f, 0.4f)
        val out = floatArrayOf(-0.4f, 0.3f, 0.2f, 0.1f)
        val into = floatArrayOf(0.2f, -0.1f, 0.5f, -0.3f)
        val initial = MathUtil.toQuaternion(-0.35f, 0.28f, 0.24f)
        val channel = splineChannel(floatArrayOf(0f, 0.5f), FloatArray(4) + a + out + into + b + FloatArray(4), "VEC4", ObjectAnimationChannel.ChannelType.ROTATION, initial)
        val inverse = MathUtil.inverseQuaternion(initial)
        for (t in listOf(0f, 0.2f, 0.5f, 0.8f, 1f)) {
            val raw = FloatArray(4) {
                (2 * t * t * t - 3 * t * t + 1) * a[it] + (t * t * t - 2 * t * t + t) * 0.5f * out[it] +
                    (3 * t * t - 2 * t * t * t) * b[it] + (t * t * t - t * t) * 0.5f * into[it]
            }
            val length = kotlin.math.sqrt(raw.map { it * it }.sum())
            val expected = expectedLegacyRotation(FloatArray(4) { raw[it] / length }, inverse)
            val actual = channel.getResult(t * 0.5f)
            val dot = (0..3).map { expected[it] * actual[it] }.sum()
            assertEquals("the same rotation at $t", 1f, kotlin.math.abs(dot), 1.0e-4f)
        }
    }

    @Test
    fun `a single spline keyframe keeps its value`() {
        val channel = splineChannel(
            floatArrayOf(0f), floatArrayOf(9f, 9f, 9f, 1f, 2f, 3f, 9f, 9f, 9f), "VEC3", ObjectAnimationChannel.ChannelType.SCALE, floatArrayOf(1f, 1f, 1f),
        )
        assertArrayEquals(floatArrayOf(1f, 2f, 3f), channel.getResult(0f), 1.0e-6f)
        assertArrayEquals(floatArrayOf(1f, 2f, 3f), channel.getResult(3f), 1.0e-6f)
        assertArrayEquals(floatArrayOf(1f, 2f, 3f), channel.interpolator.clone().interpolate(0, 0, 0.5f), 1.0e-6f)
    }

    private fun splineChannel(
        times: FloatArray, values: FloatArray, valueType: String, type: ObjectAnimationChannel.ChannelType, initial: FloatArray,
    ): ObjectAnimationChannel {
        val gltf = buildInlineGltf(times, values, valueType, type.name.lowercase(), interpolation = "CUBICSPLINE")
        val controller = Animations.createControllerFromGltf(GltfAnimationParser.parse(gltf, null)) { _, _ ->
            object : AnimationListener {
                override fun update(values: FloatArray, blend: Boolean) = Unit

                override fun initialValue(): FloatArray = initial.copyOf()

                override fun getType(): ObjectAnimationChannel.ChannelType = type
            }
        }
        val prototypes = AnimationController::class.java.getDeclaredField("prototypes").apply { isAccessible = true }.get(controller) as Map<*, *>
        return (prototypes["test_anim"] as ObjectAnimation).channels["root"]!!.single()
    }

    private fun expectedLegacyRotation(rawQuaternion: FloatArray, inverseInitial: FloatArray): FloatArray {
        val rawEuler = MathUtil.toEulerAngles(rawQuaternion)
        val legacyQuaternion = MathUtil.toQuaternion(-rawEuler[0], -rawEuler[1], rawEuler[2])
        return MathUtil.mulQuaternion(inverseInitial, legacyQuaternion)
    }

    private fun buildInlineGltf(
        times: FloatArray,
        values: FloatArray,
        valueType: String,
        path: String,
        nodeTranslation: FloatArray? = null,
        interpolation: String = "LINEAR",
    ): String {
        val timeBytes = floatArrayToBytes(times)
        val valueBytes = floatArrayToBytes(values)
        val combined = ByteArray(timeBytes.size + valueBytes.size)
        System.arraycopy(timeBytes, 0, combined, 0, timeBytes.size)
        System.arraycopy(valueBytes, 0, combined, timeBytes.size, valueBytes.size)
        val base64 = Base64.getEncoder().encodeToString(combined)
        val nodeTranslationJson = nodeTranslation?.joinToString(prefix = ", \"translation\": [", postfix = "]") ?: ""
        return """
            {
              "asset": {"version": "2.0"},
              "buffers": [{"byteLength": ${combined.size}, "uri": "data:application/octet-stream;base64,$base64"}],
              "bufferViews": [
                {"buffer": 0, "byteOffset": 0, "byteLength": ${timeBytes.size}},
                {"buffer": 0, "byteOffset": ${timeBytes.size}, "byteLength": ${valueBytes.size}}
              ],
              "accessors": [
                {"bufferView": 0, "componentType": 5126, "count": ${times.size}, "type": "SCALAR"},
                {"bufferView": 1, "componentType": 5126, "count": ${if (interpolation == "CUBICSPLINE") times.size * 3 else times.size}, "type": "$valueType"}
              ],
                            "nodes": [{"name": "root"$nodeTranslationJson}],
              "animations": [{
                "name": "test_anim",
                "samplers": [{"input": 0, "output": 1, "interpolation": "$interpolation"}],
                "channels": [{"sampler": 0, "target": {"node": 0, "path": "$path"}}]
              }]
            }
        """.trimIndent()
    }

    private fun floatArrayToBytes(values: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach(buffer::putFloat)
        return buffer.array()
    }
}
