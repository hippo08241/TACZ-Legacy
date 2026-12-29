package com.tacz.legacy.client.animation.third.player

import dev.kosmx.playerAnim.api.TransformType
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer
import dev.kosmx.playerAnim.core.util.Vec3f
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerAnimationAssetsTest {
    private fun open(name: String) =
        javaClass.getResourceAsStream("/assets/tacz/custom/tacz_default_gun/assets/tacz/player_animator/$name.player_animation.json")!!

    @Test
    fun `the default pack files are readable`() {
        val upper = setOf("hold_upper", "walk_upper", "run_upper", "aim_upper", "normal_fire_upper", "aim_fire_upper")
        val lower = setOf("hold_lower", "walk_lower", "run_lower", "crouch_lower", "crouch_walk_lower", "empty")
        listOf("rifle_default", "pistol_default", "minigun").forEach { file ->
            val names = open(file).use(PlayerAnimationAssets::parse).keys
            assertTrue("$file: $names", names.containsAll(upper + lower))
        }
    }

    @Test
    fun `loops run forever and one-shot animations stop`() {
        val rifle = open("rifle_default").use(PlayerAnimationAssets::parse)
        assertTrue(rifle.getValue("hold_upper").isInfinite)
        val fire = KeyframeAnimationPlayer(rifle.getValue("normal_fire_upper"))
        repeat(40) { fire.tick() }
        assertFalse(fire.isActive)
    }

    @Test
    fun `holding a rifle raises the right arm`() {
        val hold = KeyframeAnimationPlayer(open("rifle_default").use(PlayerAnimationAssets::parse).getValue("hold_upper"))
        hold.setupAnim(0f)
        val rotation = hold.get3DTransform("rightArm", TransformType.ROTATION, 0f, Vec3f.ZERO)
        assertTrue(rotation.toString(), rotation.x < -0.5f)
    }

    @Test
    fun `missing files are skipped`() {
        val missing = ResourceLocation("other", "missing")
        PlayerAnimationAssets.reload(setOf(PlayerAnimationAssets.DEFAULT_ID, missing)) { path ->
            assertTrue(path.path.startsWith("player_animator/") && path.path.endsWith(".json"))
            if (path.namespace == "tacz") open("rifle_default") else null
        }
        assertTrue(PlayerAnimationAssets.contains(PlayerAnimationAssets.DEFAULT_ID))
        assertFalse(PlayerAnimationAssets.contains(missing))
        assertNull(PlayerAnimationAssets.find(missing, "hold_upper"))
        assertEquals("hold_upper", PlayerAnimationAssets.find(PlayerAnimationAssets.DEFAULT_ID, "hold_upper")?.extraData?.get("name"))
    }
}
