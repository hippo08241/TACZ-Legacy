package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.testsupport.TestPlayer
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumHand
import net.minecraft.util.ResourceLocation
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaValue
import org.luaj.vm2.lib.ZeroArgFunction
import java.io.File
import java.nio.file.Files
import java.util.function.Supplier

/** 脚本的 safeAsyncTask 由服务器 tick 直接执行：出错或换枪后取消，不会让服务器崩溃（上游 GunScriptGuard）。 */
class SafeAsyncTaskTest {
    companion object {
        private lateinit var gameDir: File

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gameDir = Files.createTempDirectory("tacz-async-task").toFile()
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

    private var now = 0L
    private var calls = 0
    private val player = TestPlayer(TestWorld())

    private fun gun(id: String): ItemStack =
        ItemStack(LegacyItems.MODERN_KINETIC_GUN).also { LegacyItems.MODERN_KINETIC_GUN.setGunId(it, ResourceLocation("tacz", id)) }

    private fun schedule(body: () -> LuaValue) {
        val stack = player.heldItemMainhand
        TACZGunScriptAPI().apply {
            shooter = player
            dataHolder = ShooterDataHolder().apply { currentGunItem = Supplier { player.heldItemMainhand } }
            itemStack = stack
            initGunItem()
        }.safeAsyncTask(object : ZeroArgFunction() {
            override fun call(): LuaValue {
                calls += 1
                return body()
            }
        }, 10L, 10L, 5)
    }

    private fun tickAt(time: Long) {
        now = time
        BurstFireTaskScheduler.tick()
    }

    @Before
    fun reset() {
        BurstFireTaskScheduler.currentTimeProvider = { now }
        player.setHeldItem(EnumHand.MAIN_HAND, gun("ak47"))
    }

    @After
    fun cleanUp() = BurstFireTaskScheduler.resetForTests()

    @Test
    fun `task repeats while the gun is held`() {
        schedule { LuaValue.TRUE }
        tickAt(10L)
        tickAt(20L)
        assertEquals(2, calls)
    }

    @Test
    fun `script error cancels the task without reaching the server tick`() {
        schedule { throw LuaError("broken pack script") }
        tickAt(10L)
        tickAt(20L)
        assertEquals(1, calls)
    }

    @Test
    fun `switching to another gun cancels the task`() {
        schedule { LuaValue.TRUE }
        tickAt(10L)
        player.setHeldItem(EnumHand.MAIN_HAND, gun("glock_17"))
        tickAt(20L)
        assertEquals(1, calls)
    }
}
