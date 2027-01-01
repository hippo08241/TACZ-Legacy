package com.tacz.legacy.addon

import com.tacz.legacy.addon.ammobox.AmmoBoxBaublesConfig
import com.tacz.legacy.addon.durability.DurabilityConfig
import com.tacz.legacy.addon.mobgun.MobGunConfig
import com.tacz.legacy.addon.npc.NpcConfig
import com.tacz.legacy.addon.scope.ScopePipConfig
import com.tacz.legacy.addon.tweaks.TweaksConfig

/** 에드온 목록. 각 정의가 [AddonDefinition]을 만들므로, 초기화가 서로 물리지 않게 따로 둔다 */
internal object Addons {
    /** 설정 화면에 나오는 순서 */
    val ALL: List<AddonDefinition<*>> = listOf(
        ScopePipConfig.DEFINITION,
        AmmoBoxBaublesConfig.DEFINITION,
        MobGunConfig.DEFINITION,
        NpcConfig.DEFINITION,
        DurabilityConfig.DEFINITION,
        TweaksConfig.DEFINITION,
    )
}
