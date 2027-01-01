package com.tacz.legacy.client.animation.third.player

import dev.kosmx.playerAnim.api.TransformType
import dev.kosmx.playerAnim.core.impl.AnimationProcessor
import dev.kosmx.playerAnim.core.util.MathHelper
import dev.kosmx.playerAnim.core.util.Vec3f
import net.minecraft.client.entity.AbstractClientPlayer
import net.minecraft.client.model.ModelBase
import net.minecraft.client.model.ModelBiped
import net.minecraft.client.model.ModelRenderer
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.entity.Entity

/**
 * 把 [PlayerAnimations] 用到 1.12 的玩家模型上（PlayerAnimator 的 PlayerRendererMixin、PlayerModelMixin、HeldItemMixin）。
 *
 * 只在 RenderPlayer 画整个玩家的过程中生效，第一人称的手臂也会计算玩家模型的姿势，但不能受影响。
 */
internal object PlayerAnimationRenderer {
    /** 1.12 潜行时把整个模型下移 0.2 格，1.20 则分别移动各部位；动作里的坐标以 1.20 为准 */
    private const val SNEAK_OFFSET: Float = 3.2f
    private const val ARM_Y: Float = 2f

    /** 身体的旋转中心（方块） */
    private const val BODY_PIVOT: Float = 0.7f
    private const val PIXEL: Float = 1 / 16f

    private var renderedPlayer: AbstractClientPlayer? = null

    /** 正在画的玩家各部位的结果。身体与每件盔甲（皮革要画两次）的原版姿势相同，动作只需要算一次 */
    private val poses: Array<PartPose> = Array(PARTS) { PartPose() }

    /** RenderPlayer 设置好玩家的朝向后调用：移动、旋转整个身体 */
    @JvmStatic
    fun begin(player: AbstractClientPlayer, partialTicks: Float) {
        renderedPlayer = player
        poses.forEach(PartPose::clear)
        val animations = (player as AnimatedPlayer).`tacz$getAnimations`()
        animations.processor.setTickDelta(partialTicks)
        if (!animations.isActive) {
            return
        }
        val position = animations.processor.get3DTransform("body", TransformType.POSITION, Vec3f.ZERO)
        GlStateManager.translate(position.x, position.y + BODY_PIVOT, position.z)
        rotate(animations.processor.get3DTransform("body", TransformType.ROTATION, Vec3f.ZERO))
        GlStateManager.translate(0f, -BODY_PIVOT, 0f)
    }

    @JvmStatic
    fun end() {
        renderedPlayer = null
    }

    /** 正在用第三人称画的玩家 */
    fun isRendering(entity: Entity): Boolean = renderedPlayer === entity

    @JvmStatic
    fun isAnimating(entity: Entity): Boolean = processorOf(entity) != null

    private fun processorOf(entity: Entity): AnimationProcessor? =
        if (isRendering(entity)) (entity as AnimatedPlayer).`tacz$getAnimations`().takeIf(PlayerAnimations::isActive)?.processor else null

    /** 在原版姿势算完后修改各部位；玩家模型与盔甲模型都会经过这里 */
    @JvmStatic
    fun animate(model: ModelBiped, entity: Entity) {
        val processor = processorOf(entity) ?: return
        val offset = if (entity.isSneaking) SNEAK_OFFSET else 0f
        var index = 0
        fun update(name: String, part: ModelRenderer, y: Float = part.rotationPointY) {
            val pose = poses[index++]
            if (!pose.matches(part, y)) {
                pose.remember(part, y)
                val position = processor.get3DTransform(name, TransformType.POSITION, Vec3f(part.rotationPointX, y + offset, part.rotationPointZ))
                val rotation = processor.get3DTransform(
                    name,
                    TransformType.ROTATION,
                    Vec3f(MathHelper.clampToRadian(part.rotateAngleX), MathHelper.clampToRadian(part.rotateAngleY), MathHelper.clampToRadian(part.rotateAngleZ)),
                )
                pose.result(position.x, position.y - offset, position.z, rotation)
            }
            pose.applyTo(part)
        }
        update("head", model.bipedHead)
        ModelBase.copyModelAngles(model.bipedHead, model.bipedHeadwear)
        // 1.20 的细手臂模型在计算姿势时同样把高度设为 2
        update("leftArm", model.bipedLeftArm, ARM_Y)
        update("rightArm", model.bipedRightArm, ARM_Y)
        update("leftLeg", model.bipedLeftLeg)
        update("rightLeg", model.bipedRightLeg)
        update("torso", model.bipedBody)
    }

    /** 画手中物品之前：动作可以单独移动物品 */
    @JvmStatic
    fun transformHeldItem(entity: Entity, left: Boolean) {
        val processor = processorOf(entity) ?: return
        val part = if (left) "leftItem" else "rightItem"
        val position = processor.get3DTransform(part, TransformType.POSITION, Vec3f.ZERO)
        GlStateManager.translate(position.x * PIXEL, position.y * PIXEL, position.z * PIXEL)
        rotate(processor.get3DTransform(part, TransformType.ROTATION, Vec3f.ZERO))
    }

    private fun rotate(radians: Vec3f) {
        GlStateManager.rotate(Math.toDegrees(radians.z.toDouble()).toFloat(), 0f, 0f, 1f)
        GlStateManager.rotate(Math.toDegrees(radians.y.toDouble()).toFloat(), 0f, 1f, 0f)
        GlStateManager.rotate(Math.toDegrees(radians.x.toDouble()).toFloat(), 1f, 0f, 0f)
    }

    private const val PARTS: Int = 6
}

/** 一个部位的原版姿势，与动作算出的结果。原版姿势不同（例如其他模组的盔甲模型）时要重新计算 */
private class PartPose {
    private val input = FloatArray(6)
    private val output = FloatArray(6)
    private var known = false

    fun clear() {
        known = false
    }

    fun matches(part: ModelRenderer, y: Float): Boolean =
        known && input[0] == part.rotationPointX && input[1] == y && input[2] == part.rotationPointZ &&
            input[3] == part.rotateAngleX && input[4] == part.rotateAngleY && input[5] == part.rotateAngleZ

    fun remember(part: ModelRenderer, y: Float) {
        known = true
        input[0] = part.rotationPointX
        input[1] = y
        input[2] = part.rotationPointZ
        input[3] = part.rotateAngleX
        input[4] = part.rotateAngleY
        input[5] = part.rotateAngleZ
    }

    fun result(x: Float, y: Float, z: Float, rotation: Vec3f) {
        output[0] = x
        output[1] = y
        output[2] = z
        output[3] = rotation.x
        output[4] = rotation.y
        output[5] = rotation.z
    }

    fun applyTo(part: ModelRenderer) {
        part.setRotationPoint(output[0], output[1], output[2])
        part.rotateAngleX = output[3]
        part.rotateAngleY = output[4]
        part.rotateAngleZ = output[5]
    }
}

/** 动作会改到、而原版计算姿势时不会重置的数值；下次计算姿势前恢复 */
internal class ModelRestPose(private val model: ModelBiped) {
    private var saved = false
    private var headX = 0f
    private var headZ = 0f
    private var headRoll = 0f
    private var bodyX = 0f
    private var bodyY = 0f
    private var bodyZ = 0f
    private var bodyRoll = 0f
    private var leftArmY = 0f
    private var rightArmY = 0f
    private var leftLegX = 0f
    private var rightLegX = 0f

    fun save() {
        saved = true
        headX = model.bipedHead.rotationPointX
        headZ = model.bipedHead.rotationPointZ
        headRoll = model.bipedHead.rotateAngleZ
        bodyX = model.bipedBody.rotationPointX
        bodyY = model.bipedBody.rotationPointY
        bodyZ = model.bipedBody.rotationPointZ
        bodyRoll = model.bipedBody.rotateAngleZ
        leftArmY = model.bipedLeftArm.rotationPointY
        rightArmY = model.bipedRightArm.rotationPointY
        leftLegX = model.bipedLeftLeg.rotationPointX
        rightLegX = model.bipedRightLeg.rotationPointX
    }

    /** 没有保存过时什么也不做 */
    fun restore() {
        if (!saved) {
            return
        }
        saved = false
        model.bipedHead.rotationPointX = headX
        model.bipedHead.rotationPointZ = headZ
        model.bipedHead.rotateAngleZ = headRoll
        model.bipedBody.setRotationPoint(bodyX, bodyY, bodyZ)
        model.bipedBody.rotateAngleZ = bodyRoll
        model.bipedLeftArm.rotationPointY = leftArmY
        model.bipedRightArm.rotationPointY = rightArmY
        model.bipedLeftLeg.rotationPointX = leftLegX
        model.bipedRightLeg.rotationPointX = rightLegX
    }
}
