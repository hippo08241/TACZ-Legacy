package com.tacz.legacy.common.entity.shooter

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
    @JvmField public var shootTimestamp: Long = -1L
    @JvmField public var lastShootTimestamp: Long = -1L
    @JvmField public var meleeTimestamp: Long = -1L
    @JvmField public var meleePrepTickCount: Int = -1
    @JvmField public var drawTimestamp: Long = -1L
    @JvmField public var boltTimestamp: Long = -1L
    @JvmField public var isBolting: Boolean = false
    @JvmField public var aimingProgress: Float = 0f
    /** 上一 tick 的瞄准进度（客户端插值用） */
    @JvmField public var prevAimingProgress: Float = 0f
    @JvmField public var aimingTimestamp: Long = -1L
    @JvmField public var isAiming: Boolean = false
    @JvmField public var reloadTimestamp: Long = -1L
    @JvmField public var reloadStateType: ReloadState.StateType = ReloadState.StateType.NOT_RELOADING
    @JvmField public var currentGunItem: Supplier<ItemStack>? = null
    /** 最近一次 draw 时的“快捷栏槽位|枪械 ID”签名，用于服务端检测切枪 */
    @JvmField public var drawnGunSignature: String? = null
    @JvmField public var currentPutAwayTimeS: Float = 0f
    @JvmField public var sprintTimeS: Float = 0f
    @JvmField public var sprintTimestamp: Long = -1L
    @JvmField public var knockbackStrength: Double = -1.0
    @JvmField public var shootCount: Int = 0
    @JvmField public var isCrawling: Boolean = false
    @JvmField public var heatTimestamp: Long = -1L
    @JvmField public var scriptData: Any? = null
    /** 本次射击的蓄力进度（服务端由射击请求校验后写入，上游 1.2.0） */
    @JvmField public var chargeProgress: Float = 0f

    /**
     * 重置各个状态（与上游一致）。drawTimestamp / lastShootTimestamp / aimingTimestamp 不重置：
     * 切枪时要用上一次 drawTimestamp 计算上一把枪的收枪时间。
     */
    public fun initialData() {
        shootTimestamp = -1L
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
}
