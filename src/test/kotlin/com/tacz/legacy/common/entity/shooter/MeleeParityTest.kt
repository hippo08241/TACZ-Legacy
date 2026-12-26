package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.testsupport.TestPlayer
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.entity.SharedMonsterAttributes
import net.minecraft.init.Bootstrap
import net.minecraft.init.MobEffects
import net.minecraft.item.ItemStack
import net.minecraft.potion.PotionEffect
import net.minecraft.util.EnumHand
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.Vec3d
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.function.Supplier

/** 近战数据来源、冷却、锥形判定与伤害计算，与上游 LivingEntityMelee / ModernKineticGunItem.doMelee 一致。 */
class MeleeParityTest {
    companion object {
        private lateinit var gameDir: File

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gameDir = Files.createTempDirectory("tacz-melee").toFile()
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

    private val gunItem = LegacyItems.MODERN_KINETIC_GUN

    private fun ak47(vararg attachments: String): ItemStack = ItemStack(gunItem).also { stack ->
        gunItem.setGunId(stack, ResourceLocation("tacz", "ak47"))
        for (id in attachments) {
            val attachment = ItemStack(LegacyItems.ATTACHMENT)
            LegacyItems.ATTACHMENT.setAttachmentId(attachment, ResourceLocation("tacz", id))
            gunItem.installAttachment(stack, attachment)
        }
    }

    private class Rig(stack: ItemStack, remote: Boolean) {
        val player = TestPlayer(TestWorld(remote))
        val data = ShooterDataHolder()
        val draw = LivingEntityDrawGun(player, data)
        val melee = LivingEntityMelee(player, data, draw)

        init {
            player.setHeldItem(EnumHand.MAIN_HAND, stack)
            data.currentGunItem = Supplier { player.heldItemMainhand }
            data.drawTimestamp = com.tacz.legacy.common.foundation.GunTime.nowMillis() - 10_000L
        }
    }

    private fun source(stack: ItemStack): LivingEntityMelee.MeleeSource {
        val gunData = GunDataAccessor.getGunData(ResourceLocation("tacz", "ak47"))!!
        return LivingEntityMelee.resolveSource(gunItem, stack, gunData)!!
    }

    @Test
    fun `bayonet beats stock beats the gun's default melee`() {
        val default = source(ak47())
        assertEquals(1f, default.damage, 0f)
        assertEquals(1f, default.distance, 0f)

        val stock = source(ak47("stock_militech_b5"))
        assertEquals(5f, stock.damage, 0f)
        assertEquals(0.4f, stock.cooldown, 1e-6f)

        val bayonet = source(ak47("stock_militech_b5", "bayonet_6h3"))
        assertEquals(5f, bayonet.damage, 0f)
        assertEquals(2f, bayonet.distance, 0f)
        assertEquals(45f, bayonet.rangeAngle, 0f)

        // 枪械本身的近战距离（与刺刀距离相加）
        assertEquals(1f, GunDataAccessor.getGunData(ResourceLocation("tacz", "ak47"))!!.meleeData!!.distance, 0f)
    }

    @Test
    fun `cooldown adds the gun cooldown to the attachment cooldown`() {
        val plain = Rig(ak47(), remote = true)
        plain.data.meleeTimestamp = com.tacz.legacy.common.foundation.GunTime.nowMillis()
        // AK47 cooldown 0.7 + 默认近战 0 − 5ms 窗口
        assertTrue(plain.melee.getMeleeCoolDown() in 680L..695L)

        val stocked = Rig(ak47("stock_militech_b5"), remote = true)
        stocked.data.meleeTimestamp = com.tacz.legacy.common.foundation.GunTime.nowMillis()
        // 0.7 + 枪托 0.4
        assertTrue(stocked.melee.getMeleeCoolDown() in 1080L..1095L)
    }

    @Test
    fun `client melee records the cooldown and respects bolting`() {
        val rig = Rig(ak47(), remote = true)
        rig.data.isBolting = true
        rig.melee.melee()
        assertEquals(-1L, rig.data.meleeTimestamp)

        rig.data.isBolting = false
        rig.melee.melee()
        val first = rig.data.meleeTimestamp
        assertTrue(first > 0L)
        // 客户端不结算伤害、不排前摇
        assertEquals(-1, rig.data.meleePrepTickCount)

        rig.melee.melee()
        assertEquals("冷却中不能再次近战", first, rig.data.meleeTimestamp)
    }

    @Test
    fun `prep ticks count down before the hit`() {
        val rig = Rig(ak47(), remote = false)
        // prep 0.1 s → 2 tick，归零后的下一 tick 结算
        rig.data.meleePrepTickCount = 2
        rig.melee.tickMelee()
        assertEquals(1, rig.data.meleePrepTickCount)
        rig.melee.tickMelee()
        assertEquals(0, rig.data.meleePrepTickCount)
        rig.melee.tickMelee()
        assertEquals(-1, rig.data.meleePrepTickCount)
    }

    @Test
    fun `cone excludes targets behind and outside half the range angle`() {
        val eye = Vec3d(0.0, 0.0, 0.0)
        val look = Vec3d(0.0, 0.0, 1.0)
        assertTrue(LivingEntityMelee.isInMeleeCone(eye, look, 3.0, Vec3d(0.0, 0.0, 2.0), 45f))
        assertFalse(LivingEntityMelee.isInMeleeCone(eye, look, 3.0, Vec3d(0.0, 0.0, -1.0), 45f))
        // 与视线夹角约 29.7°（从球心算起）
        assertFalse(LivingEntityMelee.isInMeleeCone(eye, look, 3.0, Vec3d(2.0, 0.0, 0.5), 45f))
        assertTrue(LivingEntityMelee.isInMeleeCone(eye, look, 3.0, Vec3d(2.0, 0.0, 0.5), 60f))
    }

    @Test
    fun `melee damage goes through the attack damage attribute`() {
        val rig = Rig(ak47(), remote = false)
        val attribute = rig.player.getEntityAttribute(SharedMonsterAttributes.ATTACK_DAMAGE)
        assertNotNull(attribute)
        val base = attribute.baseValue
        assertEquals(6f, rig.melee.resolveDamage(6f), 1e-4f)

        // 力量 I：+3
        rig.player.addPotionEffect(PotionEffect(MobEffects.STRENGTH, 200, 0))
        assertEquals(9f, rig.melee.resolveDamage(6f), 1e-4f)
        assertEquals(base, attribute.baseValue, 0.0)
    }
}
