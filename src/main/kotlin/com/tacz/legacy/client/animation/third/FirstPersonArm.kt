package com.tacz.legacy.client.animation.third

import net.minecraft.client.entity.AbstractClientPlayer
import net.minecraft.client.model.ModelBase
import net.minecraft.client.model.ModelPlayer
import net.minecraft.client.model.ModelRenderer
import net.minecraft.client.renderer.entity.RenderPlayer
import net.minecraft.util.EnumHandSide

/**
 * 第一人称枪模上的手臂（上游 AnimationRenderContext 与 PlayerModelMixin）。
 *
 * 手臂的位置完全由枪模的手部骨骼决定，因此画的时候要去掉原版与第三人称持枪姿势的角度。
 */
internal object FirstPersonArm {
    /** 1.20 的细手臂也以 2 为高度，1.12 是 2.5 */
    private const val ARM_Y: Float = 2f

    @JvmStatic
    var isRendering: Boolean = false
        private set

    @JvmStatic
    fun render(renderer: RenderPlayer, player: AbstractClientPlayer, side: EnumHandSide) {
        val model = renderer.mainModel
        val leftY = model.bipedLeftArm.rotationPointY
        val rightY = model.bipedRightArm.rotationPointY
        isRendering = true
        try {
            if (side == EnumHandSide.RIGHT) renderer.renderRightArm(player) else renderer.renderLeftArm(player)
        } finally {
            isRendering = false
            model.bipedLeftArm.rotationPointY = leftY
            model.bipedRightArm.rotationPointY = rightY
        }
    }

    /** 原版算完姿势之后调用 */
    @JvmStatic
    fun neutralize(model: ModelPlayer) {
        reset(model.bipedRightArm, model.bipedRightArmwear)
        reset(model.bipedLeftArm, model.bipedLeftArmwear)
    }

    private fun reset(arm: ModelRenderer, sleeve: ModelRenderer) {
        arm.rotationPointY = ARM_Y
        arm.rotateAngleX = 0f
        arm.rotateAngleY = 0f
        arm.rotateAngleZ = 0f
        ModelBase.copyModelAngles(arm, sleeve)
    }
}
