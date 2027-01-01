package com.tacz.legacy.addon.tweaks.client

import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.client.gameplay.LegacyClientGunAnimationDriver
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessageTiltGun
import com.tacz.legacy.common.network.message.client.ClientMessageShareGunSound
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.client.settings.KeyBinding
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.Vec3d
import net.minecraftforge.client.settings.KeyConflictContext
import net.minecraftforge.fml.client.registry.ClientRegistry
import org.lwjgl.input.Keyboard

/** 操作调整附加内容的客户端部分：两个按键，以及倾斜枪、灵敏度、趴下视角 */
internal object TweaksClient {
    private const val CATEGORY: String = "key.category.tacz"
    private val REDUCE_SENSITIVITY: KeyBinding = KeyBinding("key.tacz.addon.reduce_sensitivity", KeyConflictContext.IN_GAME, Keyboard.KEY_NONE, CATEGORY)
    private val TILT_GUN: KeyBinding = KeyBinding("key.tacz.addon.tilt_gun", KeyConflictContext.IN_GAME, Keyboard.KEY_NONE, CATEGORY)

    /** 趴着抬头时，前方这个距离内有方块就不能再往上看（上游相同） */
    private const val CRAWL_LOOK_DISTANCE: Double = 1.5

    fun init() {
        ClientRegistry.registerKeyBinding(REDUCE_SENSITIVITY)
        ClientRegistry.registerKeyBinding(TILT_GUN)
    }

    /** 枪的动画状态机询问是否倾斜（上游 GunAnimationStateContext#shouldSlide） */
    @JvmStatic
    fun isTilting(entity: Entity): Boolean {
        val player = Minecraft.getMinecraft().player
        if (entity !is EntityLivingBase) {
            return entity.isSneaking
        }
        return Tweaks.isTilting(entity, keyDown = entity === player && TILT_GUN.isKeyDown)
    }

    /** 每个客户端 tick：把倾斜状态告诉服务端（影响散布），并让倾斜键打断疾跑 */
    fun tick(player: EntityPlayerSP) {
        val data = IGunOperator.fromLivingEntity(player).getDataHolder()
        val config = Tweaks.config
        val tilting = config != null && canTilt(player)
        if (tilting != data.isTilting) {
            data.isTilting = tilting
            if (config == null || config.betterGunTilt) {
                TACZNetworkHandler.sendToServer(ClientMessageTiltGun(tilting))
            }
        }
        data.tiltBlocksSprint = tilting && config.gun.tiltGunKeyCancelsSprint && TILT_GUN.isKeyDown
        if (data.tiltBlocksSprint && player.isSprinting) {
            player.isSprinting = false
        }
    }

    /** 手里的枪正在倾斜：枪包允许，并且满足 [isTilting] */
    private fun canTilt(player: EntityPlayerSP): Boolean {
        if (!IGun.mainHandHoldGun(player)) {
            return false
        }
        val context = LegacyClientGunAnimationDriver.resolveDisplayInstance(player.heldItemMainhand)?.animationStateMachine?.context
        return context?.shouldSlide() == true
    }

    /** 乘到鼠标灵敏度上的倍率 */
    fun sensitivity(aimingProgress: Float): Double {
        val gun = Tweaks.config?.gun ?: return 1.0
        if (!REDUCE_SENSITIVITY.isKeyDown && !(gun.tiltGunKeyTriggersReduceSensitivity && TILT_GUN.isKeyDown)) {
            return 1.0
        }
        val multiplier = gun.reduceSensitivityKeyMultiplier
        return if (gun.disableReduceSensitivityKeyWhileAiming) 1 + (multiplier - 1) * (1 - aimingProgress) else multiplier
    }

    /**
     * 趴下时能向上看的角度。上游把 acos(距离) 的弧度当成角度使用，实际效果就是面前有方块时不能再抬头，
     * 距离超过 1 格时还会得到 NaN，所以这里直接写成 0 度。
     */
    fun crawlMaxUpAngle(player: EntityPlayerSP, configured: Double): Double {
        if (!Tweaks.isOn { crawl.dynamicPitchLimit }) {
            return configured
        }
        val eye = player.getPositionEyes(1f)
        val look = Vec3d.fromPitchYaw(player.rotationPitch, player.rotationYaw).scale(CRAWL_LOOK_DISTANCE)
        val blocked = player.world.rayTraceBlocks(eye, eye.add(look), false, true, false) != null
        return if (blocked) 0.0 else configured
    }

    /** 让附近的玩家也听到自己的枪声 */
    @JvmStatic
    fun shareSound(entity: Entity?, sound: ResourceLocation, volume: Float, pitch: Float, distance: Int) {
        if (Tweaks.isOn { sharedGunSounds } && entity != null && entity === Minecraft.getMinecraft().player) {
            TACZNetworkHandler.sendToServer(ClientMessageShareGunSound(sound, volume, pitch, distance))
        }
    }
}
