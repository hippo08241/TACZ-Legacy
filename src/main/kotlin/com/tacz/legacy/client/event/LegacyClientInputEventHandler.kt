package com.tacz.legacy.client.event

import com.tacz.legacy.client.gameplay.LegacyClientPlayerGunBridge
import com.tacz.legacy.client.gameplay.LegacyClientShootCoordinator
import net.minecraftforge.client.event.GuiScreenEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent

internal object LegacyClientInputEventHandler {
    @SubscribeEvent
    fun onClientTick(event: TickEvent.ClientTickEvent): Unit {
        if (event.phase != TickEvent.Phase.END) {
            return
        }
        LegacyClientPlayerGunBridge.onClientTick()
    }

    /** 点击界面按钮后的短时间内不开火（上游 AbstractButtonMixin → clientClickButtonTimestamp） */
    @SubscribeEvent
    fun onGuiButtonClicked(event: GuiScreenEvent.ActionPerformedEvent.Pre): Unit {
        LegacyClientShootCoordinator.onGuiButtonClicked()
    }
}
