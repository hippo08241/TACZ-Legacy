package com.tacz.legacy.client.animation.third.player

import com.tacz.legacy.client.gameplay.LegacyClientGunAnimationDriver
import dev.kosmx.playerAnim.api.layered.AnimationContainer
import dev.kosmx.playerAnim.api.layered.AnimationStack
import dev.kosmx.playerAnim.api.layered.IAnimation
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer
import dev.kosmx.playerAnim.api.layered.ModifierLayer
import dev.kosmx.playerAnim.api.layered.modifier.AbstractFadeModifier
import dev.kosmx.playerAnim.api.layered.modifier.AdjustmentModifier
import dev.kosmx.playerAnim.core.data.KeyframeAnimation
import dev.kosmx.playerAnim.core.impl.AnimationProcessor
import dev.kosmx.playerAnim.core.util.Ease
import dev.kosmx.playerAnim.core.util.Vec3f
import net.minecraft.client.entity.AbstractClientPlayer
import net.minecraft.util.math.MathHelper
import java.util.Optional
import java.util.function.Function

/** 由 AbstractClientPlayerMixin 加到客户端玩家上，动作状态随玩家实体一起释放 */
internal interface AnimatedPlayer {
    fun `tacz$getAnimations`(): PlayerAnimations
}

/**
 * 一个玩家正在播放的动作。四层依次叠加，后面的覆盖前面的：
 * 下半身 → 上半身循环 → 上半身单次（开火、换弹、近战）→ 随视角转动的修正（上游 AnimationDataRegisterFactory）。
 */
internal class PlayerAnimations(player: AbstractClientPlayer) {
    val lower: PlayerAnimationLayer = PlayerAnimationLayer()
    val loopUpper: PlayerAnimationLayer = PlayerAnimationLayer()
    val onceUpper: PlayerAnimationLayer = PlayerAnimationLayer()
    private val rotation: PlayerAnimationLayer = PlayerAnimationLayer()
    private val viewAdjustment = ViewAdjustment(player)

    private val stack = AnimationStack().apply {
        addAnimLayer(93, lower)
        addAnimLayer(94, loopUpper)
        addAnimLayer(95, onceUpper)
        addAnimLayer(96, rotation)
    }

    /** 供渲染读取的结果 */
    val processor: AnimationProcessor = AnimationProcessor(stack)

    /** 上次选择动作时的 ticksExisted；-1 表示需要重新选择 */
    var lastUpdateTick: Int = -1

    val isActive: Boolean get() = stack.isActive

    fun tick(): Unit = stack.tick()

    /** [empty] 是动作文件里只含 body 的动作 */
    fun followView(empty: KeyframeAnimation) {
        val current = rotation.animation
        if (current is RotationAnimation && current.isActive && current.data === empty) {
            return
        }
        rotation.setImmediately(RotationAnimation(empty, viewAdjustment.modifier()))
    }

    fun stopFollowingView(): Unit = rotation.stop()

    fun stopAll() {
        listOf(lower, loopUpper, onceUpper, rotation).forEach(PlayerAnimationLayer::stop)
    }
}

/** 一层动作；切换与停止都用 8 tick 淡入淡出（上游 PlayerAnimationLayer 与 AnimationManager） */
internal class PlayerAnimationLayer : ModifierLayer<IAnimation>() {
    /** 循环播放：已经在播放同名动作时不打断 */
    fun loop(animation: KeyframeAnimation) {
        val current = this.animation
        if (current is KeyframeAnimationPlayer && current.isActive && current.data.extraData["name"] == animation.extraData["name"]) {
            return
        }
        fadeTo(KeyframeAnimationPlayer(animation))
    }

    /** 播放一次：上一个还没播完时忽略 */
    fun once(animation: KeyframeAnimation) {
        if (this.animation?.isActive != true) {
            fadeTo(KeyframeAnimationPlayer(animation))
        }
    }

    fun stop() {
        if (animation != null) {
            fadeTo(null)
        }
    }

    fun setImmediately(animation: IAnimation) {
        while (size() > 0) {
            removeModifier(0)
        }
        setAnimation(animation)
    }

    private fun fadeTo(animation: IAnimation?) {
        // 实体停止 tick 时淡入淡出不会结束，限制叠加的层数
        while (size() >= MAX_FADES) {
            removeModifier(0)
        }
        replaceAnimationWithFade(AbstractFadeModifier.standardFadeIn(FADE_TICKS, Ease.INOUTSINE), animation)
    }

    private companion object {
        const val FADE_TICKS: Int = 8
        const val MAX_FADES: Int = 8
    }
}

/** 把视角修正放在外层的淡出之内，与 empty 动作一起结束 */
private class RotationAnimation(val data: KeyframeAnimation, adjustment: AdjustmentModifier) : AnimationContainer<AdjustmentModifier>(adjustment) {
    init {
        adjustment.setAnim(KeyframeAnimationPlayer(data))
    }
}

/** 身体转向视线方向，头与手臂随俯仰转动（上游 AdjustmentYRotModifier） */
private class ViewAdjustment(private val player: AbstractClientPlayer) : Function<String, Optional<AdjustmentModifier.PartModifier>> {
    private var partialTicks: Float = 0f

    fun modifier(): AdjustmentModifier = object : AdjustmentModifier(this) {
        override fun setupAnim(tickDelta: Float) {
            partialTicks = tickDelta
            super.setupAnim(tickDelta)
        }

        // 修正立即生效，淡出由外层负责
        override fun getFadeIn(delta: Float): Float = 1f

        override fun getFadeOut(delta: Float): Float = 1f
    }

    override fun apply(part: String): Optional<AdjustmentModifier.PartModifier> = when (part) {
        "body" -> if (player.isRiding) Optional.empty() else bodyYaw().let { if (PlayerPoses.isLying(player)) rotate(0f, 0f, -it) else rotate(0f, -it, 0f) }
        "head" -> rotate(pitch(), 0f, 0f)
        "leftArm", "rightArm" -> if (hasFixedHands()) Optional.empty() else rotate(pitch(), 0f, 0f)
        else -> Optional.empty()
    }

    private fun bodyYaw(): Float {
        val body = lerpAngle(player.prevRenderYawOffset, player.renderYawOffset)
        val head = lerpAngle(player.prevRotationYawHead, player.rotationYawHead)
        return MathHelper.clamp(MathHelper.wrapDegrees(head - body), -MAX_YAW, MAX_YAW).radians()
    }

    private fun pitch(): Float =
        MathHelper.wrapDegrees(player.prevRotationPitch + (player.rotationPitch - player.prevRotationPitch) * partialTicks).radians()

    private fun lerpAngle(previous: Float, current: Float): Float = previous + partialTicks * MathHelper.wrapDegrees(current - previous)

    private fun hasFixedHands(): Boolean = LegacyClientGunAnimationDriver.resolveDisplayInstance(player.heldItemMainhand)?.is3rdFixedHand == true

    private fun rotate(x: Float, y: Float, z: Float): Optional<AdjustmentModifier.PartModifier> =
        Optional.of(AdjustmentModifier.PartModifier(Vec3f(x, y, z), Vec3f.ZERO))

    private fun Float.radians(): Float = Math.toRadians(toDouble()).toFloat()

    private companion object {
        const val MAX_YAW: Float = 85f
    }
}
