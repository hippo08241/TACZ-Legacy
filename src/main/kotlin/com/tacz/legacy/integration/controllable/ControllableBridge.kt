package com.tacz.legacy.integration.controllable

import com.mrcrayfish.controllable.Controllable
import com.mrcrayfish.controllable.client.BindingRegistry
import com.mrcrayfish.controllable.client.ButtonBinding
import com.mrcrayfish.controllable.client.Buttons
import com.mrcrayfish.controllable.client.Controller
import com.mrcrayfish.controllable.event.ControllerEvent
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.client.gameplay.LegacyClientGunAnimationDriver
import com.tacz.legacy.client.input.ControllerGunInput
import com.tacz.legacy.client.input.ControllerGunInput.Button
import com.tacz.legacy.client.resource.pojo.display.gun.ControllableData
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.client.Minecraft
import net.minecraft.item.ItemStack
import net.minecraftforge.client.settings.IKeyConflictContext
import net.minecraftforge.client.settings.KeyConflictContext
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/** 直接引用 Controllable 类的部分，只能经 [ControllableCompat] 调用（上游 ControllableInner） */
internal object ControllableBridge {
    private const val CATEGORY: String = "key.category.tacz"

    private open class GunContext : IKeyConflictContext {
        override fun isActive(): Boolean {
            val player = Minecraft.getMinecraft().player ?: return false
            return !KeyConflictContext.GUI.isActive && IGun.mainHandHoldGun(player)
        }

        override fun conflicts(other: IKeyConflictContext): Boolean = other is GunContext
    }

    private object CrawlContext : GunContext() {
        override fun isActive(): Boolean {
            val player = Minecraft.getMinecraft().player ?: return false
            val server = LegacyConfigManager.server
            return !KeyConflictContext.GUI.isActive && server.enableCrawl && (IGun.mainHandHoldGun(player) || server.enableCrawlWithoutGun)
        }
    }

    private val gunContext = GunContext()

    /** 判断顺序与上游相同：近战与倍率默认共用 X，瞄准时是倍率，否则是近战。值为 -1 的默认不绑定 */
    private val bindings: Map<Button, ButtonBinding> = linkedMapOf(
        Button.AIM to binding(Buttons.LEFT_TRIGGER, "key.tacz.aim.desc"),
        Button.SHOOT to binding(Buttons.RIGHT_TRIGGER, "key.tacz.shoot.desc"),
        Button.RELOAD to binding(Buttons.B, "key.tacz.reload.desc"),
        Button.MELEE to binding(Buttons.X, "key.tacz.melee.desc"),
        Button.CRAWL to ButtonBinding(Buttons.LEFT_THUMB_STICK, "key.tacz.crawl.desc", CATEGORY, CrawlContext),
        Button.ZOOM to binding(Buttons.X, "key.tacz.zoom.desc"),
        Button.FIRE_SELECT to binding(Buttons.DPAD_LEFT, "key.tacz.fire_select.desc"),
        Button.INTERACT to binding(-1, "key.tacz.interact.desc"),
        Button.INSPECT to binding(-1, "key.tacz.inspect.desc"),
    )

    private fun binding(button: Int, description: String) = ButtonBinding(button, description, CATEGORY, gunContext)

    fun register() {
        bindings.values.forEach(BindingRegistry.getInstance()::register)
        MinecraftForge.EVENT_BUS.register(this)
    }

    /** 枪械用到的按钮不再交给原版动作（攻击、使用、潜行等） */
    @SubscribeEvent
    fun onButtonInput(event: ControllerEvent.ButtonInput) {
        val gunActive = gunContext.isActive
        val handled = bindings.any { (button, binding) ->
            binding.button == event.modifiedButton && (gunActive || button == Button.CRAWL && CrawlContext.isActive) &&
                ControllerGunInput.onButton(button, event.state)
        }
        if (handled) {
            event.isCanceled = true
        }
    }

    fun updateHeldButtons() {
        val controller: Controller? = Controllable.getController()
        fun update(button: Button, active: Boolean) {
            val id = bindings.getValue(button).button
            ControllerGunInput.setHeld(button, active && id >= 0 && controller?.isButtonPressed(id) == true)
        }
        val gunActive = gunContext.isActive
        update(Button.AIM, gunActive)
        update(Button.SHOOT, gunActive)
        update(Button.CRAWL, CrawlContext.isActive)
    }

    fun rumble(gun: ItemStack, fireMode: FireMode) {
        val controller = Controllable.getController() ?: return
        val display = LegacyClientGunAnimationDriver.resolveDisplayInstance(gun) ?: return
        val data = display.getControllableData(fireMode) ?: ControllableData.defaultFor(fireMode)
        controller.sdL2Controller.rumble(data.lowFrequency, data.highFrequency, data.timeInMs)
    }
}
