package com.tacz.legacy.client.resource

import com.tacz.legacy.api.vmlib.LuaAnimationConstant
import com.tacz.legacy.api.vmlib.LuaGunAnimationConstant
import com.tacz.legacy.common.resource.GunPackScriptLoader
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertTrue
import org.junit.Test

class TACZClientLuaScriptEnvironmentTest {
    @Test
    fun `lua script functions can read animation constants from globals`() {
        val id = ResourceLocation("tacz_test", "lua_env_constants_test")
        val source =
            """
            return {
              check = function(this)
                return INPUT_DRAW == "draw"
                                    and INPUT_RELOAD == "reload"
                                    and INPUT_PUT_AWAY == "put_away"
                  and type(LOOP) == "number"
                  and type(PLAY_ONCE_STOP) == "number"
                                    and type(PLAY_ONCE_HOLD) == "number"
                                    and type(SEMI) == "number"
                                    and type(BURST) == "number"
                  and type(AUTO) == "number"
              end
            }
            """.trimIndent()

        val loader = GunPackScriptLoader(mapOf(id to source)) { globals ->
            listOf(LuaAnimationConstant(), LuaGunAnimationConstant()).forEach { it.install(globals) }
        }
        val script = loader.load(id) ?: error("expected the script to load")
        val result = script.get("check").call(script)

        assertTrue(
            "lua function should see TACZ animation constants as globals",
            result.toboolean(),
        )
    }
}