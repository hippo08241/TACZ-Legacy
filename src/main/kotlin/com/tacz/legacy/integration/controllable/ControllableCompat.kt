package com.tacz.legacy.integration.controllable

import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.integration.OptionalIntegration
import net.minecraft.item.ItemStack

/** Controllable（可选）：用手柄操作枪械，开火时手柄震动（上游 compat/controllable） */
internal object ControllableCompat {
    private val integration = OptionalIntegration("controllable")

    /** 要在 Controllable 读取按键设置（loadComplete）之前注册 */
    fun init(): Unit = integration.run { ControllableBridge.register() }

    /** 客户端每 tick 处理输入之前调用：更新按住的按钮 */
    fun tick(): Unit = integration.run { ControllableBridge.updateHeldButtons() }

    fun onGunShoot(gun: ItemStack, fireMode: FireMode): Unit = integration.run { ControllableBridge.rumble(gun, fireMode) }
}
