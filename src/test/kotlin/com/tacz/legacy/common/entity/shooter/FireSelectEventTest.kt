package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.testsupport.TestPlayer
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumHand
import net.minecraft.util.ResourceLocation
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.function.Supplier

/** 切换射击模式（上游 LivingEntityFireSelect / ModernKineticGunItem.fireSelect）。 */
class FireSelectEventTest {
    companion object {
        private lateinit var gameDir: File

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gameDir = Files.createTempDirectory("tacz-fire-select").toFile()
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

    // Forge 1.12 的 EventBus.register 需要 EventSubscriptionTransformer 在运行时给事件类补上无参构造器，
    // 单元测试里没有这个转换器，无法注册监听器；取消逻辑与其他事件相同（看 EVENT_BUS.post 的返回值），
    // 这里只验证发出事件后仍正常切换。
    @Test
    fun `fire select posts the event and cycles auto to semi to auto`() {
        val stack = ItemStack(LegacyItems.MODERN_KINETIC_GUN)
        LegacyItems.MODERN_KINETIC_GUN.setGunId(stack, ResourceLocation("tacz", "ak47"))
        LegacyItems.MODERN_KINETIC_GUN.setFireMode(stack, FireMode.AUTO)
        val player = TestPlayer(TestWorld(remote = true))
        player.setHeldItem(EnumHand.MAIN_HAND, stack)
        val data = ShooterDataHolder()
        data.currentGunItem = Supplier { player.heldItemMainhand }
        val fireSelect = LivingEntityFireSelect(player, data)

        fireSelect.fireSelect()
        assertEquals(FireMode.SEMI, LegacyItems.MODERN_KINETIC_GUN.getFireMode(stack))
        fireSelect.fireSelect()
        assertEquals(FireMode.AUTO, LegacyItems.MODERN_KINETIC_GUN.getFireMode(stack))
    }
}
