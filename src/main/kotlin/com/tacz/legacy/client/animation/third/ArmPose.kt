package com.tacz.legacy.client.animation.third

import com.tacz.legacy.addon.mobgun.MobGuns
import net.minecraft.client.model.ModelBiped
import net.minecraft.client.model.ModelRenderer
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLiving

/**
 * 持枪姿势里双臂的角度。
 *
 * 僵尸等模型在持枪姿势之后又把双臂改成向前伸（1.20.1 的上游也是这样），枪口会朝向奇怪的方向，加特林尤其明显。
 * 附加内容让生物真的用枪攻击时，画之前换回这里记下的角度。
 */
internal class ArmPose {
    private val angles = FloatArray(6)

    fun save(model: ModelBiped) {
        save(model.bipedRightArm, 0)
        save(model.bipedLeftArm, 3)
    }

    fun restore(model: ModelBiped) {
        restore(model.bipedRightArm, 0)
        restore(model.bipedLeftArm, 3)
    }

    private fun save(arm: ModelRenderer, index: Int) {
        angles[index] = arm.rotateAngleX
        angles[index + 1] = arm.rotateAngleY
        angles[index + 2] = arm.rotateAngleZ
    }

    private fun restore(arm: ModelRenderer, index: Int) {
        arm.rotateAngleX = angles[index]
        arm.rotateAngleY = angles[index + 1]
        arm.rotateAngleZ = angles[index + 2]
    }

    companion object {
        /** 正在用枪的生物 */
        @JvmStatic
        fun isNeeded(entity: Entity): Boolean = entity is EntityLiving && MobGuns.canUseGun(entity)
    }
}
