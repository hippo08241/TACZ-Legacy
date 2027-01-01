package com.tacz.legacy.addon.durability

import com.tacz.legacy.api.event.GunShootEvent
import com.tacz.legacy.client.gameplay.LegacyClientGunAnimationDriver
import com.tacz.legacy.client.gui.RecipeViewerHooks
import com.tacz.legacy.client.input.LegacyKeyBindings
import com.tacz.legacy.client.sound.TACZClientGunSoundCoordinator
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessageClearJam
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.item.ItemStack
import net.minecraft.util.text.TextComponentTranslation
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side

/** 耐久附加内容的客户端部分：卡住或坏了的枪只发出空击声，按检视键排除卡弹 */
internal object DurabilityClient {
    /** 检视动画播到这个比例时算作排除完成（上游相同），但不超过设置 JamClearTime：检视动画比上游专用的排除动画长得多 */
    private const val CLEAR_FRACTION: Float = 0.8f
    private const val DEFAULT_INSPECT_SECONDS: Float = 2f

    fun init() {
        MinecraftForge.EVENT_BUS.register(this)
        DurabilityProfiles.onChanged = {
            Minecraft.getMinecraft().addScheduledTask { RecipeViewerHooks.onRecipesChanged?.invoke() }
        }
    }

    @SubscribeEvent
    fun onShoot(event: GunShootEvent) {
        val player = Minecraft.getMinecraft().player
        if (event.logicalSide != Side.CLIENT || event.shooter !== player) return
        val blocked = GunDurability.blocked(event.gunItemStack) ?: return
        event.isCanceled = true
        TACZClientGunSoundCoordinator.playDryFireSound(player, LegacyClientGunAnimationDriver.resolveDisplayInstance(event.gunItemStack))
        if (LegacyConfigManager.addons.durability.showMessages) {
            val message = when (blocked) {
                GunDurability.Blocked.JAMMED -> TextComponentTranslation("message.tacz.addon.durability.jammed", LegacyKeyBindings.INSPECT.displayName)
                GunDurability.Blocked.BROKEN -> TextComponentTranslation("message.tacz.addon.durability.broken")
            }
            player.sendStatusMessage(message, true)
        }
    }

    /** 检视动画开始播放之后调用 */
    fun onInspect(player: EntityPlayerSP, gun: ItemStack) {
        if (player.heldItemMainhand !== gun || GunDurability.blocked(gun) != GunDurability.Blocked.JAMMED) return
        val controller = LegacyClientGunAnimationDriver.resolveDisplayInstance(gun)?.animationStateMachine?.animationController
        val seconds = controller?.getPrototypeLength("inspect")?.takeIf { it > 0f } ?: DEFAULT_INSPECT_SECONDS
        TACZNetworkHandler.sendToServer(ClientMessageClearJam((seconds * CLEAR_FRACTION * 1000f).toInt()))
    }
}
