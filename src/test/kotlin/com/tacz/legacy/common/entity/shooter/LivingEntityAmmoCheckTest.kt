package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.testsupport.TestPlayer
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.init.Bootstrap
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/** 与上游 LivingEntityAmmoCheck 一致：只有创造模式影响检查，无限备弹不在这里处理。 */
class LivingEntityAmmoCheckTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    @After
    fun reset() {
        LegacyConfigManager.common.creativePlayerConsumeAmmo = true
    }

    @Test
    fun `survival players check and consume ammo`() {
        val player = TestPlayer(TestWorld())
        val check = LivingEntityAmmoCheck(player, ShooterDataHolder())
        assertTrue(check.needCheckAmmo())
        assertTrue(check.consumesAmmoOrNot())
    }

    @Test
    fun `creative players skip reserve ammo and follow the magazine config`() {
        val player = TestPlayer(TestWorld(), creative = true)
        val check = LivingEntityAmmoCheck(player, ShooterDataHolder())
        assertFalse(check.needCheckAmmo())
        // 上游默认 CreativePlayerConsumeAmmo = true：创造模式也扣弹匣
        assertTrue(check.consumesAmmoOrNot())
        LegacyConfigManager.common.creativePlayerConsumeAmmo = false
        assertFalse(check.consumesAmmoOrNot())
    }
}
