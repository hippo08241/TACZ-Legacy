package com.tacz.legacy.client.animation.third.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** 上游 AnimationManager 的选择顺序；把上游的分支照抄一份，与合并后的规则逐个对照 */
class PlayerAnimationNamesTest {
    private val motions: List<PlayerMotion> = (0 until 128).map { bits ->
        fun bit(index: Int) = bits shr index and 1 == 1
        PlayerMotion(bit(0), bit(1), bit(2), bit(3), bit(4), bit(5), bit(6))
    }.filterNot { it.lying && it.crouching || it.flying && it.crouching }

    private fun upstreamLower(m: PlayerMotion): String? {
        if (m.lying) return null
        if (m.riding) return "ride_lower"
        if (m.flying) return "hold_lower"
        if (m.sprinting) return if (m.crouching) "crouch_walk_lower" else "run_lower"
        if (m.walking) return if (m.crouching) "crouch_walk_lower" else "walk_lower"
        return if (m.crouching) "crouch_lower" else "hold_lower"
    }

    private fun upstreamUpper(m: PlayerMotion): String {
        if (m.aiming) {
            if (!m.lying) return "aim_upper"
            return if (!m.flying && m.walking) "lie_move" else "lie_aim"
        }
        if (!m.flying && m.sprinting) return if (m.lying) "lie_move" else if (m.crouching) "crouch_walk_upper" else "run_upper"
        if (!m.flying && m.walking) return if (m.lying) "lie_move" else if (m.crouching) "crouch_walk_upper" else "walk_upper"
        return if (m.lying) "lie" else "hold_upper"
    }

    @Test
    fun `loops follow the upstream order in every pose`() {
        motions.forEach {
            assertEquals(it.toString(), upstreamLower(it), PlayerAnimationNames.lower(it))
            assertEquals(it.toString(), upstreamUpper(it), PlayerAnimationNames.loopUpper(it))
        }
    }

    @Test
    fun `one-shot animations depend on lying and aiming`() {
        assertEquals("normal_fire_upper", PlayerAnimationNames.fire(PlayerMotion()))
        assertEquals("aim_fire_upper", PlayerAnimationNames.fire(PlayerMotion(aiming = true)))
        assertEquals("lie_normal_fire", PlayerAnimationNames.fire(PlayerMotion(lying = true)))
        assertEquals("lie_aim_fire", PlayerAnimationNames.fire(PlayerMotion(lying = true, aiming = true)))
        assertEquals("reload_upper", PlayerAnimationNames.reload(PlayerMotion(aiming = true)))
        assertEquals("lie_reload", PlayerAnimationNames.reload(PlayerMotion(lying = true)))
    }

    @Test
    fun `the default rifle file has every animation`() {
        val rifle = javaClass.getResourceAsStream("/assets/tacz/custom/tacz_default_gun/assets/tacz/player_animator/rifle_default.player_animation.json")!!
            .use(PlayerAnimationAssets::parse)
        val used = motions.flatMap { listOfNotNull(PlayerAnimationNames.lower(it), PlayerAnimationNames.loopUpper(it), PlayerAnimationNames.fire(it), PlayerAnimationNames.reload(it)) }
        (used + PlayerAnimationNames.MELEE + PlayerAnimationNames.EMPTY).distinct().forEach { assertNotNull(it, rifle[it]) }
    }
}
