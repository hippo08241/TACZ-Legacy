package com.tacz.legacy.common.entity.shooter

import net.minecraft.entity.EntityLivingBase

/**
 * 客户端换弹被取消时的通知入口（通用代码不能直接引用客户端类，由 ClientProxy 注册监听）。
 * 客户端据此停止仍在播放的换弹动画。
 */
public object ReloadCancelNotifier {
    @Volatile
    public var clientListener: ((EntityLivingBase) -> Unit)? = null

    internal fun notifyCancelled(shooter: EntityLivingBase) {
        if (shooter.world.isRemote) {
            clientListener?.invoke(shooter)
        }
    }
}

/**
 * 实体请求开始疾跑时的通知入口（上游 LocalPlayerMixin#swapSprintStatus：用原始的疾跑输入尝试打断换弹）。
 * 由 ClientProxy 注册，只处理本地玩家。
 */
public object SprintAttemptNotifier {
    @Volatile
    public var clientListener: ((EntityLivingBase) -> Unit)? = null

    @JvmStatic
    public fun onSetSprinting(entity: EntityLivingBase, sprinting: Boolean) {
        if (sprinting && entity.world.isRemote) {
            clientListener?.invoke(entity)
        }
    }
}
