package com.tacz.legacy.addon

import com.tacz.legacy.addon.ammobox.AmmoBoxBaublesConfig
import com.tacz.legacy.addon.durability.DurabilityConfig
import com.tacz.legacy.addon.npc.NpcConfig
import com.tacz.legacy.addon.scope.ScopePipConfig

/** 에드온 설정 전체(tacz-addons.cfg). 에드온마다 값 객체가 하나씩 있다 */
internal class AddonConfigValues {
    val ammoBoxBaubles: AmmoBoxBaublesConfig = AmmoBoxBaublesConfig()
    val durability: DurabilityConfig = DurabilityConfig()
    val npc: NpcConfig = NpcConfig()
    val scope: ScopePipConfig = ScopePipConfig()
}
