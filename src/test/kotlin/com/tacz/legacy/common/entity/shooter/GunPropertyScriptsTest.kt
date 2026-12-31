package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.testsupport.TestPlayer
import com.tacz.legacy.testsupport.TestWorld
import java.io.File
import java.nio.file.Files
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.EnumHand
import net.minecraft.util.ResourceLocation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.luaj.vm2.LuaError

/** 枪械脚本的 modify_property 与 getNbt、getEntityUtil、getCachedProperty（上游 1.1.7 起）。 */
class GunPropertyScriptsTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    private val gameDirectory: File = Files.createTempDirectory("tacz-modify-property").toFile()
    private val player = TestPlayer(TestWorld())
    private val dataHolder = ShooterDataHolder()

    @After
    fun tearDown() {
        TACZGunPackRuntimeRegistry.clearForTests()
        gameDirectory.deleteRecursively()
    }

    private fun gun(script: String?): ItemStack {
        val pack = File(gameDirectory, "tacz/demo")
        fun write(path: String, text: String) = File(pack, path).apply { parentFile.mkdirs() }.writeText(text)
        write("gunpack.meta.json", """{"namespace":"demo"}""")
        write("data/demo/index/guns/rifle.json", """{"name":"demo","display":"demo:rifle","data":"demo:rifle","type":"rifle"}""")
        write(
            "data/demo/data/guns/rifle.json",
            """{"ammo":"demo:round","ammo_amount":20,"rpm":600,"bolt":"open_bolt","fire_mode":["auto"],"bullet":{"life":2,"bullet_amount":1,"damage":8,"speed":100,"pierce":3}${if (script == null) "" else ""","script":"demo:logic""""}}""",
        )
        script?.let { write("data/demo/scripts/logic.lua", "local M = {}\n$it\nreturn M\n") }
        TACZGunPackRuntimeRegistry.reload(gameDirectory)
        return ItemStack(LegacyItems.MODERN_KINETIC_GUN).also {
            LegacyItems.MODERN_KINETIC_GUN.setGunId(it, ResourceLocation("demo", "rifle"))
            player.setHeldItem(EnumHand.MAIN_HAND, it)
        }
    }

    private fun <T : Any> modify(stack: ItemStack, id: String, original: T): T = GunPropertyScripts.modify(dataHolder, stack, player, id, original)

    @Test
    fun `scripts change values and keep the type of each property`() {
        val stack = gun(
            """
            function M.modify_property(api, id, value)
              if id == "damage" then return value * 2 end
              if id == "bullet_amount" then return 5 end
              if id == "burst_shoot_interval" then return value + 50 end
              if id == "explode_enabled" then return true end
              if id == "knockback" then return nil end
              return value
            end
            """.trimIndent(),
        )
        assertEquals(17.0f, modify(stack, GunPropertyScripts.DAMAGE, 8.5f), 0f)
        assertEquals(5, modify(stack, GunPropertyScripts.BULLET_AMOUNT, 1))
        assertEquals(150L, modify(stack, GunPropertyScripts.BURST_SHOOT_INTERVAL, 100L))
        assertTrue(modify(stack, GunPropertyScripts.EXPLODE_ENABLED, false))
        assertFalse(modify(stack, GunPropertyScripts.IGNITE_ENTITY, false))
        assertEquals("the same as in the original mod", 0.0f, modify(stack, GunPropertyScripts.KNOCKBACK, 0.5f), 0f)
    }

    @Test
    fun `a missing or broken hook keeps the original value`() {
        assertEquals(3.0f, modify(gun(null), GunPropertyScripts.DAMAGE, 3.0f), 0f)
        assertEquals(3.0f, modify(gun("function M.shoot(api) end"), GunPropertyScripts.DAMAGE, 3.0f), 0f)
        assertEquals(3.0f, modify(gun("function M.modify_property(api, id, value) return nothing.here end"), GunPropertyScripts.DAMAGE, 3.0f), 0f)
        assertEquals(3.0f, modify(ItemStack(net.minecraft.init.Items.STICK), GunPropertyScripts.DAMAGE, 3.0f), 0f)
    }

    @Test
    fun `scripts read nbt, the shooter and the calculated properties`() {
        val stack = gun(
            """
            function M.modify_property(api, id, value)
              if id == "damage" then
                api:getNbt():putInt("Hits", api:getNbt():getInt("Hits") + 1)
                return api:getCachedProperty("pierce") + api:getEntityUtil():getHealth()
              end
              return value
            end
            """.trimIndent(),
        )
        stack.tagCompound = (stack.tagCompound ?: NBTTagCompound()).apply { setInteger("Hits", 4) }
        assertEquals(3f + player.health, modify(stack, GunPropertyScripts.DAMAGE, 1.0f), 0f)
        assertEquals(5, stack.tagCompound!!.getInteger("Hits"))

        val api = TACZGunScriptAPI.create(player, dataHolder, stack)
        assertEquals(100.0, api.getCachedProperty("ammo_speed").todouble(), 0.0)
        assertEquals(600, api.getCachedProperty("rpm").toint())
        assertTrue("tables have no defined value", api.getCachedProperty("damage").isnil())
        assertThrows(LuaError::class.java) { api.getCachedProperty("not_a_property") }
    }
}
