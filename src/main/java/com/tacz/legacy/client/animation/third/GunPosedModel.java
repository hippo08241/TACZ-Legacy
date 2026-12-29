package com.tacz.legacy.client.animation.third;

import net.minecraft.entity.Entity;

/** 由 ModelBipedGunPoseMixin 加到人形模型上 */
public interface GunPosedModel {
    /** 应用第三人称持枪姿势；同一次计算姿势中只生效一次 */
    void tacz$applyGunPose(Entity entity);
}
