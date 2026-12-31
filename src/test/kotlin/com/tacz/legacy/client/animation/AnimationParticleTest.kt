package com.tacz.legacy.client.animation

import com.google.gson.GsonBuilder
import com.tacz.legacy.api.client.animation.ObjectAnimationParticleChannel
import com.tacz.legacy.api.client.animation.ParticleEffectData
import com.tacz.legacy.client.resource.pojo.animation.bedrock.BedrockAnimation
import com.tacz.legacy.client.resource.pojo.animation.bedrock.ParticleEffectKeyframes
import com.tacz.legacy.client.resource.serialize.ParticleEffectKeyframesSerializer
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Test

/** 动画 particle_effects：读取两种写法，播放经过关键帧时各触发一次（上游 ObjectAnimationParticleChannel）。 */
class AnimationParticleTest {
    private val gson = GsonBuilder().registerTypeAdapter(ParticleEffectKeyframes::class.java, ParticleEffectKeyframesSerializer()).create()

    @Test
    fun `both notations are read and broken entries are skipped`() {
        val animation = gson.fromJson(
            """{"particle_effects":{"0.5":"tacz:smoke","0.0":{"effect":"tacz:flash","locator":"barrel"},"start":"tacz:never","1.0":3}}""",
            BedrockAnimation::class.java,
        )
        val keyframes = animation.particleEffects!!.keyframes
        assertEquals(listOf(0.0, 0.5), keyframes.keys.toList())
        assertEquals(listOf("tacz:flash", "tacz:smoke"), keyframes.values.map { it.effect.toString() })
        assertEquals(listOf("barrel", null), keyframes.values.map { it.locator })
    }

    private val channel = ObjectAnimationParticleChannel(
        doubleArrayOf(0.0, 0.5, 1.0),
        arrayOf("start", "middle", "end").map { ParticleEffectData(ResourceLocation("demo", it), null) }.toTypedArray(),
    )

    private fun collect(from: Double, to: Double): List<String> =
        ArrayList<ParticleEffectData>().also { channel.collectParticles(from, to, it) }.map { it.effect.path }

    @Test
    fun `each keyframe is triggered once while the animation passes it`() {
        assertEquals("the first keyframe is played at the start", listOf("start"), collect(0.0, 0.2))
        assertEquals(emptyList<String>(), collect(0.2, 0.4))
        assertEquals(listOf("middle"), collect(0.4, 0.6))
        assertEquals(listOf("middle", "end"), collect(0.4, 1.5))
        assertEquals("no time passed", emptyList<String>(), collect(0.5, 0.5))
        assertEquals("a loop starts over", listOf("start", "end"), collect(0.9, 0.1))
    }
}
