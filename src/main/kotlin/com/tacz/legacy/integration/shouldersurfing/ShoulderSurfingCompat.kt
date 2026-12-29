package com.tacz.legacy.integration.shouldersurfing

import com.tacz.legacy.integration.OptionalIntegration

/** Shoulder Surfing Reloaded（可选）：越肩视角（上游 compat/shouldersurfing） */
internal object ShoulderSurfingCompat {
    private val integration = OptionalIntegration("shouldersurfing")

    /** 当前是越肩视角：此时即使是第三人称、正在瞄准也显示准星 */
    fun showCrosshair(): Boolean = integration.call(false) { ShoulderSurfingBridge.isShoulderSurfing() }
}
