package com.tacz.legacy.client.animation.third.player

import com.tacz.legacy.addon.npc.client.NpcAvatars
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.event.GunDrawEvent
import com.tacz.legacy.api.event.GunMeleeEvent
import com.tacz.legacy.api.event.GunReloadEvent
import com.tacz.legacy.api.event.GunShootEvent
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.client.gameplay.LegacyClientGunAnimationDriver
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.integration.aquaacrobatics.AquaAcrobaticsCompat
import dev.kosmx.playerAnim.core.data.KeyframeAnimation
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.AbstractClientPlayer
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.client.event.RenderPlayerEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import net.minecraftforge.fml.relauncher.Side

/** 影响第三人称持枪动作的姿势 */
internal object PlayerPoses {
    /** 睡觉、爬梯、游泳、鞘翅飞行时保持原版姿势（上游 PlayerAnimatorCompat#canPlayAnimation） */
    fun allowsGunPose(entity: EntityLivingBase): Boolean =
        !entity.isPlayerSleeping && !entity.isOnLadder && !entity.isElytraFlying && !(entity is EntityPlayer && AquaAcrobaticsCompat.isSwimming(entity))

    fun isLying(player: EntityPlayer): Boolean = AquaAcrobaticsCompat.isLying(player)
}

/**
 * 按玩家的状态与枪械事件选择第三人称动作（上游 compat/playeranimator 的 AnimationManager）。
 *
 * 上游只有安装了 PlayerAnimator 才有这些动作；1.12 没有这个模组，因此内置它的播放引擎，由 EnablePlayerAnimation 配置开关。
 */
internal object PlayerAnimationManager {
    private const val WALKING_SPEED: Float = 0.05f

    /** [stack] 是否有可以播放的第三人称动作；有时不再使用 [com.tacz.legacy.client.animation.third.ThirdPersonGunPose] */
    fun hasAnimation(stack: ItemStack): Boolean = animationFileOf(stack) != null

    private fun animationFileOf(stack: ItemStack): ResourceLocation? {
        if (!LegacyConfigManager.client.enablePlayerAnimation || stack.item !is IGun) {
            return null
        }
        return LegacyClientGunAnimationDriver.resolveDisplayInstance(stack)?.playerAnimator3rd?.takeIf(PlayerAnimationAssets::contains)
    }

    @SubscribeEvent
    fun onPlayerTick(event: TickEvent.PlayerTickEvent) {
        if (event.phase == TickEvent.Phase.START && event.side == Side.CLIENT) {
            (event.player as? AnimatedPlayer)?.`tacz$getAnimations`()?.tick()
        }
    }

    @SubscribeEvent
    fun onClientTick(event: TickEvent.ClientTickEvent) {
        val mc = Minecraft.getMinecraft()
        val world = mc.world ?: return
        if (event.phase == TickEvent.Phase.END && !mc.isGamePaused) {
            world.playerEntities.forEach { (it as? AbstractClientPlayer)?.let(::update) }
        }
    }

    /** 刚出现的玩家可能在下一次客户端 tick 之前就要渲染 */
    @SubscribeEvent
    fun onRenderPlayer(event: RenderPlayerEvent.Pre) {
        (event.entityPlayer as? AbstractClientPlayer)?.let(::update)
    }

    private fun update(player: AbstractClientPlayer) {
        val animations = (player as AnimatedPlayer).`tacz$getAnimations`()
        if (animations.lastUpdateTick == player.ticksExisted || (animations.lastUpdateTick != -1 && Minecraft.getMinecraft().isGamePaused)) {
            return
        }
        animations.lastUpdateTick = player.ticksExisted
        val file = animationFileOf(player.heldItemMainhand)?.takeIf { PlayerPoses.allowsGunPose(player) }
        if (file == null) {
            animations.stopAll()
            return
        }
        val motion = motionOf(player)
        fun animation(name: String): KeyframeAnimation? = PlayerAnimationAssets.find(file, name)
        // 文件里没有某个动作时保持当前动作
        val lower = PlayerAnimationNames.lower(motion)
        if (lower == null) animations.lower.stop() else animation(lower)?.let(animations.lower::loop)
        animation(PlayerAnimationNames.loopUpper(motion))?.let(animations.loopUpper::loop)
        val empty = animation(PlayerAnimationNames.EMPTY)
        if (empty == null) animations.stopFollowingView() else animations.followView(empty)
    }

    private fun motionOf(player: AbstractClientPlayer): PlayerMotion {
        val lying = PlayerPoses.isLying(player)
        val flying = player.capabilities.isFlying && !player.onGround
        return PlayerMotion(
            lying = lying,
            crouching = player.isSneaking && !lying && !flying,
            sprinting = player.isSprinting,
            walking = player.limbSwingAmount > WALKING_SPEED,
            flying = flying,
            riding = player.isRiding,
            aiming = IGunOperator.fromLivingEntity(player).getSynAimingProgress() > 0f,
        )
    }

    private fun playOnce(shooter: EntityLivingBase, stack: ItemStack, side: Side, name: (PlayerMotion) -> String) {
        if (side != Side.CLIENT) {
            return
        }
        val player = NpcAvatars.shown(shooter) as? AbstractClientPlayer ?: return
        val file = animationFileOf(stack) ?: return
        PlayerAnimationAssets.find(file, name(motionOf(player)))?.let((player as AnimatedPlayer).`tacz$getAnimations`().onceUpper::once)
    }

    @SubscribeEvent
    fun onShoot(event: GunShootEvent): Unit = playOnce(event.shooter, event.gunItemStack, event.logicalSide, PlayerAnimationNames::fire)

    @SubscribeEvent
    fun onReload(event: GunReloadEvent): Unit = playOnce(event.entity, event.gunItemStack, event.logicalSide, PlayerAnimationNames::reload)

    @SubscribeEvent
    fun onMelee(event: GunMeleeEvent): Unit =
        playOnce(event.shooter, event.gunItemStack, event.logicalSide) { PlayerAnimationNames.MELEE[event.shooter.rng.nextInt(PlayerAnimationNames.MELEE.size)] }

    @SubscribeEvent
    fun onDraw(event: GunDrawEvent) {
        if (event.logicalSide != Side.CLIENT) {
            return
        }
        val player = NpcAvatars.shown(event.entity) as? AbstractClientPlayer ?: return
        val animations = (player as AnimatedPlayer).`tacz$getAnimations`()
        animations.lastUpdateTick = -1
        if (event.currentGunItem.item is IGun || event.previousGunItem.item is IGun) {
            animations.stopAll()
        }
    }
}
