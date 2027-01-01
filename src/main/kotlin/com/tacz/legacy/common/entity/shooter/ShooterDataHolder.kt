package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.addon.mobgun.MobGunGoal
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.api.entity.ReloadState
import net.minecraft.item.ItemStack
import java.util.function.Supplier

/**
 * 每个 LivingEntity 持有的枪械操作状态数据。
 * 与上游 TACZ ShooterDataHolder 字段一致。
 */
public class ShooterDataHolder {
    @JvmField public var baseTimestamp: Long = GunTime.nowMillis()
    /** 最近一次与再上一次射击的时间，以 [baseTimestamp] 为原点；没有射击过时为 [NOT_SHOT]，更换基准后可能是其他负数 */
    @JvmField public var shootTimestamp: Long = NOT_SHOT
    @JvmField public var lastShootTimestamp: Long = NOT_SHOT
    @JvmField public var meleeTimestamp: Long = -1L
    @JvmField public var meleePrepTickCount: Int = -1
    @JvmField public var drawTimestamp: Long = -1L
    @JvmField public var boltTimestamp: Long = -1L
    @JvmField public var isBolting: Boolean = false
    @JvmField public var aimingProgress: Float = 0f
    /** 上一 tick 的瞄准进度（客户端插值用） */
    @JvmField public var prevAimingProgress: Float = 0f
    /** 服务端最后一次同步给旁观者的瞄准进度，-1 表示从未同步 */
    @JvmField public var lastSyncedAimingProgress: Float = -1f
    @JvmField public var aimingTimestamp: Long = -1L
    @JvmField public var isAiming: Boolean = false
    @JvmField public var reloadTimestamp: Long = -1L
    @JvmField public var reloadStateType: ReloadState.StateType = ReloadState.StateType.NOT_RELOADING
    @JvmField public var currentGunItem: Supplier<ItemStack>? = null
    /** 最近一次 draw 时的快捷栏槽位与枪械 ID，用于服务端检测切枪 */
    @JvmField public var drawnGunSignature: DrawnGun? = null
    @JvmField public var currentPutAwayTimeS: Float = 0f
    @JvmField public var sprintTimeS: Float = 0f
    @JvmField public var sprintTimestamp: Long = -1L
    /** 生物上次计算持枪移速时的物品与状态，见 LivingEntitySpeedModifier */
    @JvmField internal var speedStack: ItemStack? = null
    @JvmField internal var speedState: Int = -1
    /** 拿过枪的普通生物用枪攻击的 AI 任务 */
    @JvmField internal var mobGunGoal: MobGunGoal? = null
    @JvmField public var knockbackStrength: Double = -1.0
    @JvmField public var shootCount: Int = 0
    @JvmField public var isCrawling: Boolean = false
    /** 手里的枪正在倾斜（附加内容：操作调整），服务端的值由客户端告知 */
    @JvmField public var isTilting: Boolean = false
    /** 客户端：按着倾斜键，不能疾跑 */
    @JvmField public var tiltBlocksSprint: Boolean = false
    @JvmField public var heatTimestamp: Long = -1L
    @JvmField public var scriptData: Any? = null
    /** 本次射击的蓄力进度（服务端由射击请求校验后写入，上游 1.2.0） */
    @JvmField public var chargeProgress: Float = 0f

    /**
     * 更换基准时间（时间戳同步握手），同时平移以基准为原点的相对时间戳，保持它们对应的实际时刻不变。
     * 上游只改 baseTimestamp：重新同步后新的射击时间戳从 0 附近开始，而旧的 shootTimestamp 仍是很大的相对值，
     * 射击冷却会一直判定为未结束，直到新时间追上旧值。
     */
    public fun rebaseTimestamp(newBase: Long) {
        val shift = baseTimestamp - newBase
        shootTimestamp = shifted(shootTimestamp, shift)
        lastShootTimestamp = shifted(lastShootTimestamp, shift)
        baseTimestamp = newBase
    }

    /** 平移后恰好等于 [NOT_SHOT] 时提前 1 毫秒，避免被当成没有射击过 */
    private fun shifted(timestamp: Long, shift: Long): Long = when {
        timestamp == NOT_SHOT -> NOT_SHOT
        timestamp + shift == NOT_SHOT -> NOT_SHOT - 1L
        else -> timestamp + shift
    }

    /** 进入世界后还没有射击过 */
    internal fun hasNeverShot(): Boolean = shootTimestamp == NOT_SHOT && lastShootTimestamp == NOT_SHOT

    /**
     * 重置各个状态（与上游一致）。drawTimestamp / lastShootTimestamp / aimingTimestamp 不重置：
     * 切枪时要用上一次 drawTimestamp 计算上一把枪的收枪时间。
     */
    public fun initialData() {
        shootTimestamp = NOT_SHOT
        meleeTimestamp = -1L
        meleePrepTickCount = -1
        boltTimestamp = -1L
        isBolting = false
        aimingProgress = 0f
        prevAimingProgress = 0f
        isAiming = false
        reloadTimestamp = -1L
        reloadStateType = ReloadState.StateType.NOT_RELOADING
        sprintTimeS = 0f
        sprintTimestamp = -1L
        shootCount = 0
        heatTimestamp = -1L
        scriptData = null
        chargeProgress = 0f
    }

    public companion object {
        /** 没有射击过。更换基准时间后，射击过的时间也会是负数，所以不能用 “< 0” 判断 */
        public const val NOT_SHOT: Long = -1L
    }
}
