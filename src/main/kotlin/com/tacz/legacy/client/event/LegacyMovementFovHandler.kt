package com.tacz.legacy.client.event

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.client.Minecraft
import net.minecraftforge.client.event.FOVUpdateEvent
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/**
 * 持枪时固定移动带来的视野变化（与上游 CameraSetupEvent.onComputeMovementFov 一致，受 DisableMovementAttributeFov 控制）。
 *
 * 原版按移动速度属性缩放视野，冲刺、速度药水、减速等都会让画面忽大忽小，持枪瞄准时很干扰。
 * 持枪时只保留飞行（×1.1）和冲刺（×1.15）两种固定变化。
 */
internal object LegacyMovementFovHandler {
    private const val FLYING_FOV: Float = 1.1f
    private const val SPRINTING_FOV: Float = 1.15f

    @SubscribeEvent(priority = EventPriority.LOW)
    fun onFovUpdate(event: FOVUpdateEvent) {
        if (!LegacyConfigManager.client.disableMovementAttributeFov) {
            return
        }
        val player = event.entity
        if (player !== Minecraft.getMinecraft().player || player.heldItemMainhand.item !is IGun) {
            return
        }
        val flying = if (player.capabilities.isFlying) FLYING_FOV else 1.0f
        event.newfov = if (player.isSprinting) SPRINTING_FOV * flying else flying
    }
}
