package com.tacz.legacy.addon.ammobox

import com.tacz.legacy.addon.AddonConfigValues
import com.tacz.legacy.addon.AddonDefinition
import com.tacz.legacy.common.config.BooleanOption
import com.tacz.legacy.common.config.ChoiceOption
import com.tacz.legacy.common.config.IntOption

/** 탄약 상자를 장신구 칸에 넣는 에드온의 설정 */
internal class AmmoBoxBaublesConfig {
    var enabled: Boolean = false

    /** 탄약 상자가 들어가는 장신구 칸. baubles.api.BaubleType의 이름(소문자) */
    var slot: String = "belt"

    /** BaublesEX에서만: 탄약 상자 전용 칸의 수 */
    var extraSlots: Int = 1

    internal companion object {
        private const val ID: String = "ammo_box_baubles"

        val DEFINITION: AddonDefinition<AmmoBoxBaublesConfig> = AddonDefinition(
            ID,
            "Curios For Ammo Box: wear ammo boxes in a bauble slot. Guns take ammo from worn boxes. Needs Baubles or BaublesEX.",
            AddonConfigValues::ammoBoxBaubles,
            synced = listOf(
                BooleanOption("Enabled", ID, "Enable this add-on.", AmmoBoxBaublesConfig::enabled),
                ChoiceOption(
                    "Slot", ID,
                    "The bauble slot for ammo boxes. trinket: any slot. With BaublesEX it is only used when ExtraSlots is 0.",
                    AmmoBoxBaublesConfig::slot, listOf("belt", "charm", "body", "head", "amulet", "ring", "trinket"), { it },
                ),
                IntOption(
                    "ExtraSlots", ID,
                    "BaublesEX only: number of additional slots just for ammo boxes. Restart the game after changing this or enabling the add-on.",
                    AmmoBoxBaublesConfig::extraSlots, 0, 9,
                ),
            ),
        )
    }
}
