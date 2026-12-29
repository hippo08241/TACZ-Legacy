package com.tacz.legacy.client.foundation

import com.mrcrayfish.controllable.Controllable
import com.mrcrayfish.controllable.ButtonStates
import com.mrcrayfish.controllable.client.Buttons
import com.mrcrayfish.controllable.client.Controller
import com.mrcrayfish.controllable.event.ControllerEvent
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.client.input.ControllerGunInput
import com.tacz.legacy.client.input.ControllerGunInput.Button
import com.tacz.legacy.client.input.LegacyKeyBindings
import com.tacz.legacy.common.block.LegacyBlocks
import com.tacz.legacy.integration.controllable.ControllableCompat
import com.teamderpy.shouldersurfing.client.ShoulderInstance
import com.teamderpy.shouldersurfing.config.Perspective
import net.minecraft.client.Minecraft
import net.minecraft.client.settings.KeyBinding
import net.minecraft.init.Blocks
import net.minecraftforge.common.MinecraftForge
import tschipp.carryon.common.handler.ListHandler

/**
 * 在装了 Carry On、Shoulder Surfing、Controllable 的测试客户端里检查连接是否生效。
 * 直接引用这些模组的类，只有三个都安装时才能使用。
 */
internal object CompatScene {
    private val mc: Minecraft get() = Minecraft.getMinecraft()

    /** 虚拟屏幕上的窗口没有焦点，枪械不会响应输入；检查期间当作有焦点 */
    fun setFocused(focused: Boolean) {
        mc.inGameHasFocus = focused
    }

    fun setShoulderSurfing(enabled: Boolean) {
        ShoulderInstance.getInstance().changePerspective(if (enabled) Perspective.SHOULDER_SURFING else Perspective.FIRST_PERSON)
    }

    fun checkCarryOn() {
        val own = LegacyBlocks.GUN_SMITH_TABLE
        report("CARRY_ON", ListHandler.isForbidden(own) && !ListHandler.isForbidden(Blocks.CHEST))
    }

    /** 发送一次手柄按钮，返回枪械是否接管了它 */
    private fun press(button: Int, down: Boolean = true): Boolean =
        MinecraftForge.EVENT_BUS.post(ControllerEvent.ButtonInput(null, button, down))

    fun checkButtonsWhileHoldingGun(aiming: Boolean) {
        val name = if (aiming) "CONTROLLER_AIMING" else "CONTROLLER_HIP"
        val expected = mapOf(Buttons.A to false, Buttons.X to true, Buttons.RIGHT_TRIGGER to true, Buttons.LEFT_TRIGGER to true, Buttons.B to true)
        val actual = expected.keys.associateWith { press(it) }
        report(name, actual == expected, actual)
        val zoom = ControllerGunInput.consumePress(Button.ZOOM)
        val melee = ControllerGunInput.consumePress(Button.MELEE)
        report("${name}_X_BUTTON", zoom == aiming && melee != aiming, "zoom=$zoom melee=$melee")
        report("${name}_HELD", heldWithFakeController(Buttons.LEFT_TRIGGER, Button.AIM, LegacyKeyBindings.AIM))
        ControllerGunInput.clear()
        ControllableCompat.tick()
    }

    fun checkButtonsWithoutGun() {
        val handled = listOf(Buttons.X, Buttons.RIGHT_TRIGGER, Buttons.LEFT_TRIGGER, Buttons.B).filter { press(it) }
        report("CONTROLLER_NO_GUN", handled.isEmpty(), handled)
        ControllerGunInput.clear()
    }

    fun pressReload() {
        press(Buttons.B)
    }

    fun checkReloading() {
        val state = IGunOperator.fromLivingEntity(mc.player).getSynReloadState().stateType
        report("CONTROLLER_RELOAD", state.isReloading(), state)
    }

    /** 没有真实手柄：临时放一个只有按钮状态的手柄，只更新一次输入就拿走 */
    private fun heldWithFakeController(buttonId: Int, button: Button, key: KeyBinding): Boolean {
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as sun.misc.Unsafe
        val fake = unsafe.allocateInstance(Controller::class.java) as Controller
        val states = ButtonStates()
        ButtonStates::class.java.getDeclaredMethod("setState", Int::class.java, Boolean::class.java).apply { isAccessible = true }.invoke(states, buttonId, true)
        Controller::class.java.getDeclaredField("states").apply { isAccessible = true }.set(fake, states)
        val current = Controllable::class.java.getDeclaredField("controller").apply { isAccessible = true }
        val previous = current.get(null)
        return try {
            current.set(null, fake)
            ControllableCompat.tick()
            ControllerGunInput.isDown(key, button)
        } finally {
            current.set(null, previous)
        }
    }

    private fun report(name: String, passed: Boolean, detail: Any = "") {
        TACZLegacy.logger.info("[FocusedSmoke] COMPAT_{} {} {}", if (passed) "PASS" else "FAIL", name, detail)
    }
}
