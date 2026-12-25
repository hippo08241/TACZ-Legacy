package com.tacz.legacy.common.resource

import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.item.LegacyItems
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 物品提示数值与上游 AttachmentDataUtils.*WithAttachment 的口径一致。 */
class TooltipStatsTest {
    companion object {
        private lateinit var gameDir: File

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gameDir = Files.createTempDirectory("tacz-tooltip-stats").toFile()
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

    private fun stats(gun: String, fireMode: FireMode = FireMode.SEMI): TACZGunPropertyResolver.TooltipStats {
        val id = ResourceLocation("tacz", gun)
        val stack = ItemStack(LegacyItems.MODERN_KINETIC_GUN).apply {
            LegacyItems.MODERN_KINETIC_GUN.setGunId(this, id)
            LegacyItems.MODERN_KINETIC_GUN.setFireMode(this, fireMode)
        }
        return TACZGunPropertyResolver.resolveTooltipStats(stack, LegacyItems.MODERN_KINETIC_GUN, GunDataAccessor.getGunData(id)!!)
    }

    @Test
    fun `fire mode adjust changes tooltip damage, armor ignore and headshot`() {
        val semi = stats("fn_fal", FireMode.SEMI)
        val auto = stats("fn_fal", FireMode.AUTO)
        assertEquals(13.0, semi.damage, 1e-6)
        assertEquals(12.0, auto.damage, 1e-6)
        assertEquals(semi.armorIgnore - 0.1, auto.armorIgnore, 1e-6)
        assertEquals(semi.headShotMultiplier - 0.3, auto.headShotMultiplier, 1e-6)
    }

    @Test
    fun `shotgun pellets and explosion damage follow upstream rules`() {
        val shotgun = stats("m870")
        assertEquals(36.0, shotgun.damage, 1e-6)
        assertEquals(9, shotgun.bulletAmount)
        assertNull("m870 explosion data has explode=false", shotgun.explosionDamage)

        assertEquals(50.0, stats("m320").explosionDamage!!, 1e-6)
    }

    @Test
    fun `damage base multiplier config is applied`() {
        val before = LegacyConfigManager.server.damageBaseMultiplier
        try {
            LegacyConfigManager.server.damageBaseMultiplier = 2.0
            assertEquals(26.0, stats("fn_fal").damage, 1e-6)
            assertEquals(100.0, stats("m320").explosionDamage!!, 1e-6)
        } finally {
            LegacyConfigManager.server.damageBaseMultiplier = before
        }
    }
}
