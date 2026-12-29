package com.tacz.legacy.integration.hurttimer

import arekkuusu.betterhurttimer.api.BHTAPI
import arekkuusu.betterhurttimer.api.capability.data.HurtSourceInfo
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.entity.BulletDamageSources

/** 直接引用对方的类，只能由 [HurtTimerCompat] 调用 */
internal object HurtTimerBridge {
    /** 分支版多了“是否累积伤害”这个参数 */
    private const val WORSE_HURT_TIMER_PARAMETERS: Int = 3

    fun exemptBullets() {
        if (HurtSourceInfo::class.java.constructors.none { it.parameterCount == WORSE_HURT_TIMER_PARAMETERS }) {
            return
        }
        // 键按正则匹配；玩家在它的配置里写了子弹时以玩家的设置为准
        if (BHTAPI.DAMAGE_SOURCE_INFO_MAP.containsKey("${BulletDamageSources.TYPE_PREFIX}any")) {
            return
        }
        BHTAPI.addSource(HurtSourceInfo("^${BulletDamageSources.TYPE_PREFIX}.*$", false, 0))
        TACZLegacy.logger.info("Registered bullets with Worse Hurt Timer")
    }
}
