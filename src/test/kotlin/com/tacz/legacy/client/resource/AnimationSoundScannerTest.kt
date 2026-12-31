package com.tacz.legacy.client.resource

import com.google.gson.GsonBuilder
import com.google.gson.stream.JsonReader
import com.tacz.legacy.client.resource.pojo.animation.bedrock.AnimationKeyframes
import com.tacz.legacy.client.resource.pojo.animation.bedrock.BedrockAnimationFile
import com.tacz.legacy.client.resource.pojo.animation.bedrock.ParticleEffectKeyframes
import com.tacz.legacy.client.resource.pojo.animation.bedrock.SoundEffectKeyframes
import com.tacz.legacy.client.resource.serialize.AnimationKeyframesSerializer
import com.tacz.legacy.client.resource.serialize.ParticleEffectKeyframesSerializer
import com.tacz.legacy.client.resource.serialize.SoundEffectKeyframesSerializer
import java.io.File
import java.io.StringReader
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationSoundScannerTest {
    private val gson = GsonBuilder()
        .registerTypeAdapter(ResourceLocation::class.java, ResourceLocation.Serializer())
        .registerTypeAdapter(AnimationKeyframes::class.java, AnimationKeyframesSerializer())
        .registerTypeAdapter(SoundEffectKeyframes::class.java, SoundEffectKeyframesSerializer())
        .registerTypeAdapter(ParticleEffectKeyframes::class.java, ParticleEffectKeyframesSerializer())
        .create()

    /** 完整读取动画后得到的声音，用来对照 */
    private fun parsed(json: String): Set<Triple<String, Double, ResourceLocation>> {
        val file = gson.fromJson<BedrockAnimationFile>(JsonReader(StringReader(json)).apply { isLenient = true }, BedrockAnimationFile::class.java)
        return file.animations.orEmpty().flatMap { (name, animation) ->
            animation.soundEffects?.keyframes.orEmpty().map { (time, sound) -> Triple(name, time, sound) }
        }.toSet()
    }

    private fun scanned(json: String): Set<Triple<String, Double, ResourceLocation>> =
        AnimationSoundScanner.scan(json).orEmpty().map { Triple(it.animation, it.time.toDouble(), ResourceLocation(it.effect)) }.toSet()

    @Test
    fun `finds the same sounds as reading the whole animation for the default pack`() {
        val files = File("src/main/resources/assets/tacz/custom/tacz_default_gun/assets/tacz/animations")
            .walkTopDown().filter { it.name.endsWith(".animation.json") }.toList()
        assertTrue(files.size > 20)
        val sounds = files.sumOf { file ->
            val json = file.readText()
            parsed(json).also { assertEquals(file.name, it, scanned(json)) }.size
        }
        assertTrue(sounds > 100)
    }

    @Test
    fun `skips other values and unexpected shapes`() {
        val json = """
            {"format_version":"1.8.0","other":[1,{"sound_effects":{"0":{"effect":"tacz:no"}}}],
             "animations":{
               "a":{"loop":true,"bones":{"x":{"rotation":[0,0,0]}},"sound_effects":{"0.5":{"locator":"l","effect":"tacz:yes"},"1.0":{"effect":3},"1.5":"text"}},
               "b":{"sound_effects":[]},
               "c":5}}
        """.trimIndent()
        assertEquals(listOf("a 0.5 tacz:yes"), AnimationSoundScanner.scan(json)?.map { "${it.animation} ${it.time} ${it.effect}" })
    }

    @Test
    fun `returns null when there are no animations`() {
        assertNull(AnimationSoundScanner.scan("""{"format_version":"1.8.0"}"""))
        assertNull(AnimationSoundScanner.scan("""{"animations":{}}"""))
    }
}
