package com.tacz.legacy.integration.hurttimer

import com.tacz.legacy.integration.OptionalIntegration

/**
 * Worse Hurt Timer：它按伤害来源的名称分别计算无敌时间，没有写进配置的来源一律使用生物的默认值（20 tick），
 * 清掉 hurtResistantTime 也没有用，连射和霰弹只剩第一发有伤害。这里把子弹登记为没有无敌时间。
 *
 * 原版 Better Hurt Timer 使用同一个 modid，但不处理没有登记的来源，不需要这样做。
 */
internal object HurtTimerCompat {
    private val integration = OptionalIntegration("betterhurttimer")

    /** 它在 postInit 读取自己的配置，要等所有模组的 postInit 结束之后再调用 */
    fun init(): Unit = integration.run(HurtTimerBridge::exemptBullets)
}
