package com.tacz.legacy.common.entity.shooter

import net.minecraft.util.math.MathHelper
import kotlin.math.abs
import kotlin.math.max

/**
 * 客户端射击请求的服务端校验（防止改过的客户端借助请求里的数值作弊）。
 */
public object ShotRequestValidation {
    /** 客户端时间戳早于服务端的容许量（上游 -300 ms） */
    public const val NETWORK_EARLY_TOLERANCE_MS: Long = 300L

    /** 客户端视角与服务端已知视角允许的最大偏差（度），超过时改用服务端视角 */
    public const val MAX_ANGLE_DEVIATION_DEG: Float = 45f

    /**
     * 客户端时间戳晚于服务端的容许量（上游：300 ms 网络波动 + 2 个 tick 的时间，tick 时间至少 50 ms）。
     * @param lastTickMs 服务端最近一个 tick 实际花费的时间
     */
    @JvmStatic
    public fun networkLateToleranceMs(lastTickMs: Double): Long = 300L + (max(lastTickMs, 50.0) * 2).toLong()

    @JvmStatic
    public fun isTimestampAcceptable(alpha: Long, lastTickMs: Double): Boolean =
        alpha >= -NETWORK_EARLY_TOLERANCE_MS && alpha <= networkLateToleranceMs(lastTickMs)

    /**
     * 决定射击方向。客户端在两个 tick 之间开火，服务端的视角最多落后一个 tick，所以优先用客户端发来的视角；
     * 但它不是有限值时拒绝（返回 null），与服务端视角相差超过 [MAX_ANGLE_DEVIATION_DEG] 时改用服务端视角，
     * 防止"屏幕朝一边、子弹朝另一边"的静默瞄准。
     */
    @JvmStatic
    public fun resolveShotAngles(clientPitch: Float, clientYaw: Float, serverPitch: Float, serverYaw: Float): FloatArray? {
        if (!clientPitch.isFinite() || !clientYaw.isFinite()) return null
        val pitch = clientPitch.coerceIn(-90f, 90f)
        val pitchDiff = abs(pitch - serverPitch)
        val yawDiff = abs(MathHelper.wrapDegrees(clientYaw - serverYaw))
        if (pitchDiff > MAX_ANGLE_DEVIATION_DEG || yawDiff > MAX_ANGLE_DEVIATION_DEG) {
            return floatArrayOf(serverPitch, serverYaw)
        }
        return floatArrayOf(pitch, clientYaw)
    }
}
