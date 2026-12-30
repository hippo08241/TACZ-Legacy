package com.tacz.legacy.harness

/** 截图时改变的显示参数；默认值与正常游戏相同。由混入读取 */
internal object CaptureOverrides {
    private const val DEFAULT_FLASH_MS: Long = 50L

    /** 枪口火焰显示时间 */
    @JvmField
    val MUZZLE_FLASH_HOLD_MS: Long = java.lang.Long.getLong("tacz.focusedSmoke.muzzleFlashHoldMs", DEFAULT_FLASH_MS)

    /** 枪口粒子的时间流速 */
    @JvmField
    val PARTICLE_TIME_SCALE: Float = positive("particleTimeScale")

    @JvmField
    val TRACER_SIZE: Float = positive("tracerSizeMultiplier")

    @JvmField
    val TRACER_LENGTH: Float = positive("tracerLengthMultiplier")

    /** 子弹初速倍率（生成实体时应用） */
    val bulletSpeed: Float = positive("bulletSpeedMultiplier")

    /** 为了截图而延长火焰时，不恢复“失焦暂停”，否则虚拟屏幕上会立即弹出暂停菜单 */
    val holdsFlash: Boolean get() = MUZZLE_FLASH_HOLD_MS > DEFAULT_FLASH_MS

    fun describe(): String? = "bulletSpeedMultiplier=$bulletSpeed tracerSizeMultiplier=$TRACER_SIZE tracerLengthMultiplier=$TRACER_LENGTH"
        .takeIf { bulletSpeed != 1f || TRACER_SIZE != 1f || TRACER_LENGTH != 1f }

    private fun positive(name: String): Float =
        System.getProperty("tacz.focusedSmoke.$name")?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f } ?: 1f
}
