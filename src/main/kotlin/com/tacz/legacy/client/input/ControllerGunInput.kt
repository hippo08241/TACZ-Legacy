package com.tacz.legacy.client.input

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.integration.aquaacrobatics.AquaAcrobaticsCompat
import net.minecraft.client.Minecraft
import net.minecraft.client.settings.KeyBinding
import java.util.EnumSet

/**
 * 手柄对枪械按键的输入（上游各 *Key 的 on…ControllerPress）。
 *
 * 由手柄模组的连接写入，[com.tacz.legacy.client.gameplay.LegacyClientPlayerGunBridge] 每 tick 与键鼠输入合并读取。
 * 只在客户端线程使用。
 */
internal object ControllerGunInput {
    enum class Button { AIM, SHOOT, CRAWL, RELOAD, MELEE, ZOOM, FIRE_SELECT, INTERACT, INSPECT }

    /** 决定一次按钮输入是否由枪械处理所需的状态 */
    data class State(
        val aiming: Boolean,
        val holdToAim: Boolean,
        val holdToCrawl: Boolean,
        val canCrawl: Boolean,
        val canReload: Boolean,
        val hasTarget: Boolean,
    )

    private val held: EnumSet<Button> = EnumSet.noneOf(Button::class.java)
    private val pressed: EnumSet<Button> = EnumSet.noneOf(Button::class.java)

    /** 按下或松开了 [button]；返回 true 表示由枪械处理，不再执行该按钮的原版动作 */
    fun onButton(button: Button, down: Boolean): Boolean {
        val state = currentState() ?: return button == Button.SHOOT
        if (!handles(button, down, state)) {
            return false
        }
        // 开火只看是否按住
        if (down && button != Button.SHOOT) {
            pressed += button
        }
        return true
    }

    /** 与上游各按键的返回值相同 */
    internal fun handles(button: Button, down: Boolean, state: State): Boolean = when (button) {
        Button.SHOOT -> true
        Button.AIM -> down || state.holdToAim
        Button.CRAWL -> state.canCrawl && (down || state.holdToCrawl)
        Button.RELOAD -> down && state.canReload
        Button.MELEE -> down && !state.aiming
        Button.ZOOM -> down && state.aiming
        Button.INTERACT -> down && state.hasTarget
        Button.FIRE_SELECT, Button.INSPECT -> down
    }

    fun setHeld(button: Button, down: Boolean) {
        if (down) held += button else held -= button
    }

    fun isDown(key: KeyBinding, button: Button): Boolean = key.isKeyDown || button in held

    /** 取走一次按下；键鼠与手柄都没有新的按下时为 false */
    fun consumePress(key: KeyBinding, button: Button): Boolean = key.isPressed || consumePress(button)

    fun consumePress(button: Button): Boolean = pressed.remove(button)

    fun clear() {
        held.clear()
        pressed.clear()
    }

    /** 不在操作角色时为 null */
    private fun currentState(): State? {
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: return null
        if (!LegacyInputExtraCheck.isInGame() || player.isSpectator) {
            return null
        }
        val stack = player.heldItemMainhand
        val gun = stack.item as? IGun
        val server = LegacyConfigManager.server
        val client = LegacyConfigManager.client
        return State(
            aiming = IGunOperator.fromLivingEntity(player).getSynIsAiming(),
            holdToAim = client.holdToAim,
            holdToCrawl = client.holdToCrawl,
            canCrawl = server.enableCrawl && AquaAcrobaticsCompat.isLoaded && !player.isRiding &&
                if (gun == null) server.enableCrawlWithoutGun else GunDataAccessor.getGunData(gun.getGunId(stack))?.canCrawl ?: false,
            canReload = gun != null && !gun.useInventoryAmmo(stack),
            hasTarget = mc.objectMouseOver != null,
        )
    }
}
