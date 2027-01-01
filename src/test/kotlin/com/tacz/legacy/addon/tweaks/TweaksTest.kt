package com.tacz.legacy.addon.tweaks

import com.tacz.legacy.addon.tweaks.client.MonoSounds
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.entity.BulletDamageSources
import com.tacz.legacy.common.resource.TACZGunPropertyResolver
import net.minecraft.util.DamageSource
import net.minecraft.util.ResourceLocation
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.sound.sampled.AudioFormat

class TweaksTest {
    private val config: TweaksConfig get() = LegacyConfigManager.addons.tweaks

    @After
    fun tearDown() {
        config.enabled = false
        config.bulletProtection = false
        config.gun.reloadDiscardsMagazine = false
        config.modifiers.values.forEach {
            it.addend = 0.0
            it.multiplier = 1.0
            it.function = ""
        }
    }

    /** 꺼져 있으면 켜져 있는 항목도 효과가 없다 */
    @Test
    fun `nothing changes while the add-on is off`() {
        config.modifiers.getValue(GunValue.DAMAGE).multiplier = 5.0
        config.gun.reloadDiscardsMagazine = true
        assertTrue(config.gun.shootWhileSprinting)
        assertFalse(Tweaks.gun { shootWhileSprinting })
        assertFalse(Tweaks.isOn { alwaysFilterByHand })
        assertEquals(3.0, Tweaks.eval(GunValue.DAMAGE, 3.0), 0.0)
        assertFalse(Tweaks.discardsMagazine(ResourceLocation("tacz:ak47")))
        config.enabled = true
        assertTrue(Tweaks.gun { shootWhileSprinting })
        assertEquals(15.0, Tweaks.eval(GunValue.DAMAGE, 3.0), 0.0)
        assertTrue(Tweaks.discardsMagazine(ResourceLocation("tacz:ak47")))
        assertFalse(Tweaks.discardsMagazine(ResourceLocation("tacz:m870")))
    }

    @Test
    fun `addition, multiplication, then the formula`() {
        config.enabled = true
        val rpm = config.modifiers.getValue(GunValue.RPM)
        rpm.addend = 10.0
        rpm.multiplier = 2.0
        assertEquals(220.0, Tweaks.eval(GunValue.RPM, 100.0), 0.0)
        rpm.function = "if (x > 200) then y = r + 5 else y = x * 3 end"
        assertEquals(105.0, Tweaks.eval(GunValue.RPM, 100.0), 0.0)
        assertEquals(120.0, Tweaks.eval(GunValue.RPM, 10.0), 0.0)
        assertEquals("다른 수치는 그대로", 7f, Tweaks.eval(GunValue.SPEED, 7f), 0f)
    }

    @Test
    fun `the spread of several states is combined`() {
        val spread = mapOf("stand" to 4f, "move" to 6f, "sneak" to 2f, "lie" to 1f, "aim" to 0.4f)
        fun combined(vararg states: String) = TACZGunPropertyResolver.combinedInaccuracy(spread, states.toList())
        assertEquals(4f, combined(), 1.0e-6f)
        assertEquals(0.2f, combined("sneak", "aim"), 1.0e-6f)
        assertEquals("움직이면 더 퍼진다", 0.6f, combined("move", "aim"), 1.0e-6f)
        assertEquals("웅크리기와 기울이기", 1f, combined("sneak", "sneak"), 1.0e-6f)
        assertEquals("서 있을 때 0이면 더한다", 3f, TACZGunPropertyResolver.combinedInaccuracy(mapOf("stand" to 0f, "move" to 1f, "sneak" to 2f), listOf("move", "sneak")), 0f)
    }

    @Test
    fun `only bullets are reduced by projectile protection`() {
        val bullet = DamageSource(BulletDamageSources.TYPE_PREFIX + "tacz_9mm")
        assertFalse(Tweaks.isReducedByProjectileProtection(bullet))
        config.enabled = true
        assertFalse(Tweaks.isReducedByProjectileProtection(bullet))
        config.bulletProtection = true
        assertTrue(Tweaks.isReducedByProjectileProtection(bullet))
        assertFalse(Tweaks.isReducedByProjectileProtection(DamageSource.GENERIC))
    }

    @Test
    fun `stereo sounds are mixed into one channel`() {
        val stereo = AudioFormat(44100f, 16, 2, true, false)
        // 왼쪽 1000, 오른쪽 -500 → 250 / 왼쪽 -32768, 오른쪽 -32768 → -32768
        val data = byteArrayOf(0xE8.toByte(), 3, 0x0C, 0xFE.toByte(), 0, 0x80.toByte(), 0, 0x80.toByte())
        val (mixed, format) = MonoSounds.mix(data, stereo)
        assertArrayEquals(byteArrayOf(250.toByte(), 0, 0, 0x80.toByte()), mixed)
        assertEquals(1, format.channels)
        assertEquals(44100f, format.sampleRate, 0f)
        val bigEndian = MonoSounds.mix(byteArrayOf(3, 0xE8.toByte(), 0xFE.toByte(), 0x0C), AudioFormat(44100f, 16, 2, true, true)).first
        assertArrayEquals(byteArrayOf(0, 250.toByte()), bigEndian)
        val mono = AudioFormat(44100f, 16, 1, true, false)
        assertSame("이미 모노면 그대로", data, MonoSounds.mix(data, mono).first)
    }
}
