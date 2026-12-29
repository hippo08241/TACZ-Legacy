package com.tacz.legacy.client.animation.third.player

/** 选择动作所需的玩家状态 */
internal data class PlayerMotion(
    val lying: Boolean = false,
    val crouching: Boolean = false,
    val sprinting: Boolean = false,
    val walking: Boolean = false,
    val flying: Boolean = false,
    val riding: Boolean = false,
    val aiming: Boolean = false,
)

/** 动作文件里的名称与选择规则（上游 AnimationName 与 AnimationManager） */
internal object PlayerAnimationNames {
    /** 只含 body，用来挂接随视角转动的修正 */
    const val EMPTY: String = "empty"

    val MELEE: List<String> = listOf("melee_upper", "melee_2_upper", "melee_3_upper")

    /** 下半身循环动作；趴下时为 null（由上半身动作控制整个身体） */
    fun lower(motion: PlayerMotion): String? = when {
        motion.lying -> null
        motion.riding -> "ride_lower"
        motion.flying -> "hold_lower"
        motion.crouching && (motion.sprinting || motion.walking) -> "crouch_walk_lower"
        motion.sprinting -> "run_lower"
        motion.walking -> "walk_lower"
        motion.crouching -> "crouch_lower"
        else -> "hold_lower"
    }

    /** 上半身循环动作 */
    fun loopUpper(motion: PlayerMotion): String {
        val moving = !motion.flying && (motion.walking || motion.sprinting)
        if (motion.aiming) {
            // 瞄准时只有走动会改变趴下的动作；站着瞄准时不分走动
            return when {
                !motion.lying -> "aim_upper"
                !motion.flying && motion.walking -> "lie_move"
                else -> "lie_aim"
            }
        }
        return when {
            motion.lying -> if (moving) "lie_move" else "lie"
            !moving -> "hold_upper"
            motion.crouching -> "crouch_walk_upper"
            motion.sprinting -> "run_upper"
            else -> "walk_upper"
        }
    }

    fun fire(motion: PlayerMotion): String = when {
        motion.lying -> if (motion.aiming) "lie_aim_fire" else "lie_normal_fire"
        motion.aiming -> "aim_fire_upper"
        else -> "normal_fire_upper"
    }

    fun reload(motion: PlayerMotion): String = if (motion.lying) "lie_reload" else "reload_upper"
}
