package com.tacz.legacy.client.event

import com.tacz.legacy.api.client.event.SwapItemWithOffHand
import com.tacz.legacy.client.gameplay.LegacyClientPlayerGunBridge
import com.tacz.legacy.client.gameplay.LegacyClientShootCoordinator
import com.tacz.legacy.common.foundation.GunTime
import net.minecraft.client.Minecraft
import net.minecraftforge.client.event.GuiScreenEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent

internal object LegacyClientInputEventHandler {
    @SubscribeEvent
    fun onClientTick(event: TickEvent.ClientTickEvent): Unit {
        // 枪械时间跟随单人游戏暂停（上游 GunTime / SBM AnimationClocks.client）
        GunTime.updatePaused(Minecraft.getMinecraft().isGamePaused)
        if (event.phase != TickEvent.Phase.END) {
            return
        }
        LegacyClientPlayerGunBridge.onClientTick()
    }

    @SubscribeEvent
    fun onRenderTick(event: TickEvent.RenderTickEvent): Unit {
        if (event.phase == TickEvent.Phase.START) {
            GunTime.updatePaused(Minecraft.getMinecraft().isGamePaused)
        }
    }

    @SubscribeEvent
    fun onSwapOffHand(event: SwapItemWithOffHand): Unit = LegacyClientPlayerGunBridge.onSwapOffHand()

    /** 点击界面按钮后的短时间内不开火（上游 AbstractButtonMixin → clientClickButtonTimestamp） */
    @SubscribeEvent
    fun onGuiButtonClicked(event: GuiScreenEvent.ActionPerformedEvent.Pre): Unit {
        LegacyClientShootCoordinator.onGuiButtonClicked()
    }
}
