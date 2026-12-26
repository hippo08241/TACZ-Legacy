package com.tacz.legacy.common.resource

import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.common.item.LegacyItems
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 与上游 AttachmentCacheProperty 各 modifier 的 initCache / eval 一致。 */
class GunPropertyCacheTest {
    companion object {
        private lateinit var gameDir: File

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gameDir = Files.createTempDirectory("tacz-gun-property-cache").toFile()
            TACZGunPackRuntimeRegistry.clearForTests()
            DefaultGunPackExporter.exportIfNeeded(gameDir)
        }

        @JvmStatic
        @AfterClass
        fun tearDown() {
            TACZGunPackRuntimeRegistry.clearForTests()
            gameDir.deleteRecursively()
        }
    }

    private val gunItem get() = LegacyItems.MODERN_KINETIC_GUN

    private fun gun(path: String, fireMode: FireMode = FireMode.SEMI, vararg attachments: String): ItemStack =
        ItemStack(gunItem).also { stack ->
            gunItem.setGunId(stack, ResourceLocation("tacz", path))
            gunItem.setFireMode(stack, fireMode)
            attachments.forEach { id ->
                val attachment = ItemStack(LegacyItems.ATTACHMENT)
                LegacyItems.ATTACHMENT.setAttachmentId(attachment, ResourceLocation("tacz", id))
                gunItem.installAttachment(stack, attachment)
            }
        }

    private fun props(stack: ItemStack): GunPropertyCache = assertNotNull(GunPropertyCache.of(stack)).let { GunPropertyCache.of(stack)!! }

    private fun interval(stack: ItemStack): Long {
        val gunId = gunItem.getGunId(stack)
        return GunPropertyCache.shootIntervalMs(stack, gunItem, gunId, GunDataAccessor.getGunData(gunId)!!)
    }

    @Test
    fun `fire mode adjust changes rpm, damage and inaccuracy`() {
        // FN FAL：350 RPM，全自动 +300 RPM、伤害 -1、散布 +0.3 / 开镜 +0.05
        val semi = props(gun("fn_fal", FireMode.SEMI))
        val auto = props(gun("fn_fal", FireMode.AUTO))
        assertEquals(350, semi.rpm)
        assertEquals(650, auto.rpm)
        assertEquals(60_000L / 350, interval(gun("fn_fal", FireMode.SEMI)))
        assertEquals(60_000L / 650, interval(gun("fn_fal", FireMode.AUTO)))
        assertEquals(semi.damage.first().damage - 1f, auto.damage.first().damage, 1e-4f)
        assertEquals(semi.inaccuracy.getValue("stand") + 0.3f, auto.inaccuracy.getValue("stand"), 1e-4f)
        assertEquals(semi.inaccuracy.getValue("aim") + 0.05f, auto.inaccuracy.getValue("aim"), 1e-4f)
    }

    @Test
    fun `bullet speed uses the global bullet speed modifier`() {
        // 上游：速度 × GlobalBulletSpeedModifier(默认 2) / 20 —— 原来的弹速只有一半
        val fal = props(gun("fn_fal"))
        assertEquals(350f, fal.ammoSpeed, 1e-4f)
        assertEquals(35f, fal.processedSpeed(), 1e-4f)
    }

    @Test
    fun `silencer modifies sound, ads, effective range and inaccuracy`() {
        // ursus：ads +0.035、散布 ×1.15、有效射程 ×1.2、枪声距离 -18 并使用消音音效
        val plain = props(gun("ak47"))
        val silenced = props(gun("ak47", FireMode.SEMI, "muzzle_silencer_ursus"))
        assertEquals(64, plain.soundDistance)
        assertFalse(plain.useSilenceSound)
        assertEquals(46, silenced.soundDistance)
        assertTrue(silenced.useSilenceSound)
        assertEquals(plain.aimTimeS + 0.035f, silenced.aimTimeS, 1e-4f)
        assertEquals(plain.effectiveRange * 1.2f, silenced.effectiveRange, 1e-3f)
        // 配件的 inaccuracy 只影响站立/移动
        assertEquals(plain.inaccuracy.getValue("stand") * 1.15f, silenced.inaccuracy.getValue("stand"), 1e-4f)
        assertEquals(plain.inaccuracy.getValue("aim"), silenced.inaccuracy.getValue("aim"), 1e-6f)
    }

    @Test
    fun `explosive ammo mod turns on explosion with upstream defaults and function modifiers`() {
        val plain = props(gun("ai_awp"))
        val he = props(gun("ai_awp", FireMode.SEMI, "ammo_mod_he"))
        assertNull(plain.explosion)
        val explosion = assertNotNull(he.explosion).let { he.explosion!! }
        assertTrue(explosion.explode)
        // AWP 子弹自带 explode=false 的爆炸参数（伤害 25、半径 1.25、击退），由 HE 弹开启
        assertEquals(1.25f, explosion.radius, 1e-4f)
        assertEquals(25f, explosion.damage, 1e-4f)
        assertTrue(explosion.knockback)
        // 子弹没有爆炸参数时，从上游 ExplosionModifier 的默认值（半径 0.5、伤害 2）开始
        val defaultsOnly = GunPropertyCache.compute(
            TACZGunPackRuntimeRegistry.getSnapshot(),
            TACZGunPackRuntimeRegistry.getSnapshot().guns.getValue(ResourceLocation("tacz", "ak47")).data.raw,
            ResourceLocation("tacz", "ak47"),
            GunDataAccessor.getGunData(ResourceLocation("tacz", "ak47"))!!,
            FireMode.SEMI,
            listOf(ResourceLocation("tacz", "ammo_mod_he")),
        ).explosion!!
        assertEquals(0.5f, defaultsOnly.radius, 1e-4f)
        assertEquals(2f, defaultsOnly.damage, 1e-4f)
        // head_shot / pierce 都是 "y = 1"
        assertEquals(1f, he.headShotMultiplier, 1e-6f)
        assertEquals(1, he.pierce)
        assertEquals(plain.armorIgnore * 0.5f, he.armorIgnore, 1e-4f)
        assertEquals(Math.round(plain.rpm * 0.85).toInt(), he.rpm)
    }

    @Test
    fun `cache is reused until the attachments change`() {
        val stack = gun("ak47")
        val first = GunPropertyCache.of(stack)
        assertSame(first, GunPropertyCache.of(stack))
        val attachment = ItemStack(LegacyItems.ATTACHMENT)
        LegacyItems.ATTACHMENT.setAttachmentId(attachment, ResourceLocation("tacz", "muzzle_silencer_ursus"))
        gunItem.installAttachment(stack, attachment)
        val second = GunPropertyCache.of(stack)
        assertNotSame(first, second)
        assertEquals(46, second!!.soundDistance)
    }
}
