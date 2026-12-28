package com.tacz.legacy.client.resource

import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializer
import com.tacz.legacy.sound.SoundManager
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Test

class GunDisplayInstanceHitFeedbackSoundTest {
    private val gson = GsonBuilder()
        .registerTypeAdapter(
            ResourceLocation::class.java,
            JsonDeserializer<ResourceLocation> { json, _, _ -> ResourceLocation(json.asString) },
        )
        .create()

    @Test
    fun `gun display instance supplies default hit feedback sounds when missing`() {
        val display = gson.fromJson(
            """
            {
              "model": "tacz:gun/model/test_geo",
              "texture": "tacz:gun/uv/test",
              "sounds": {
                "shoot": "demo:test/shoot"
              }
            }
            """.trimIndent(),
            com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay::class.java,
        ).also { it.init() }

        val ctor = GunDisplayInstance::class.java.getDeclaredConstructor()
        ctor.isAccessible = true
        val instance = ctor.newInstance()
        val checkSounds = GunDisplayInstance::class.java.getDeclaredMethod(
            "checkSounds",
            com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay::class.java,
        )
        checkSounds.isAccessible = true
        checkSounds.invoke(instance, display)

        assertEquals(ResourceLocation("tacz", SoundManager.HEAD_HIT_SOUND), instance.getSound(SoundManager.HEAD_HIT_SOUND))
        assertEquals(ResourceLocation("tacz", SoundManager.FLESH_HIT_SOUND), instance.getSound(SoundManager.FLESH_HIT_SOUND))
        assertEquals(ResourceLocation("tacz", SoundManager.KILL_SOUND), instance.getSound(SoundManager.KILL_SOUND))
        // 원작 1.2.0: 빈 탄창 격발·발사 모드 전환·근접 3종도 기본값
        assertEquals(ResourceLocation("tacz", SoundManager.DRY_FIRE_SOUND), instance.getSound(SoundManager.DRY_FIRE_SOUND))
        assertEquals(ResourceLocation("tacz", SoundManager.FIRE_SELECT), instance.getSound(SoundManager.FIRE_SELECT))
        assertEquals(ResourceLocation("tacz", "melee_bayonet/melee_bayonet_01"), instance.getSound(SoundManager.MELEE_BAYONET))
        assertEquals(ResourceLocation("tacz", "melee_stock/melee_stock_01"), instance.getSound(SoundManager.MELEE_STOCK))
        assertEquals(ResourceLocation("tacz", "melee_stock/melee_stock_02"), instance.getSound(SoundManager.MELEE_PUSH))
        assertEquals(ResourceLocation("demo", "test/shoot"), instance.getSound(SoundManager.SHOOT_SOUND))
    }

    @Test
    fun `display without sounds gets no defaults like upstream`() {
        val display = gson.fromJson("""{"model": "tacz:gun/model/test_geo"}""",
            com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay::class.java).also { it.init() }
        val ctor = GunDisplayInstance::class.java.getDeclaredConstructor()
        ctor.isAccessible = true
        val instance = ctor.newInstance()
        val checkSounds = GunDisplayInstance::class.java.getDeclaredMethod(
            "checkSounds",
            com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay::class.java,
        )
        checkSounds.isAccessible = true
        checkSounds.invoke(instance, display)
        assertEquals(null, instance.getSound(SoundManager.DRY_FIRE_SOUND))
    }
}