package com.tacz.legacy.api.entity

import com.tacz.legacy.common.entity.shooter.ShooterDataHolder
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import java.util.function.Supplier

/**
 * 枪械操作者接口，由 LivingEntity 通过 Mixin 实现。
 * 与上游 TACZ IGunOperator 行为保持一致。
 */
public interface IGunOperator {
    public fun getSynShootCoolDown(): Long
    public fun getSynMeleeCoolDown(): Long
    public fun getSynDrawCoolDown(): Long
    public fun getSynIsBolting(): Boolean
    public fun getSynReloadState(): ReloadState
    public fun getSynAimingProgress(): Float
    public fun getSynIsAiming(): Boolean
    public fun getSynSprintTime(): Float

    public fun initialData()
    public fun draw(itemStackSupplier: Supplier<ItemStack>)
    /** 切到非枪物品：重置状态并计入上一把枪的收枪时间 */
    public fun holster()
    public fun bolt()
    public fun reload()
    /** 打断换弹：只调用枪械脚本的 interrupt_reload（与上游一致），由脚本决定是否、何时结束换弹 */
    public fun cancelReload()
    /** 立即结束换弹并停止客户端换弹动画（移植版专用，用于撤销被服务端拒绝的换弹） */
    public fun forceCancelReload()
    public fun fireSelect()
    public fun melee()
    /** 没有蓄力信息的射击（其他模组调用等），蓄力进度按 0 处理 */
    public fun shoot(pitch: Supplier<Float>, yaw: Supplier<Float>, timestamp: Long): ShootResult
    /** 带客户端蓄力进度的射击（上游 1.2.0），服务端会检查进度是否合理 */
    public fun shoot(pitch: Supplier<Float>, yaw: Supplier<Float>, timestamp: Long, chargeProgress: Float): ShootResult

    public fun needCheckAmmo(): Boolean
    public fun consumesAmmoOrNot(): Boolean
    public fun getProcessedSprintStatus(): Float
    public fun aim(isAim: Boolean)

    /** 切换已安装的可变倍率瞄具的倍率（与上游 IGunOperator.zoom 一致） */
    public fun zoom()

    /** 把弹匣与膛内子弹退回背包（与上游 IGunOperator.unloadAmmo 一致），仅服务端生效 */
    public fun unloadAmmo()

    /** 请求趴下/站起（与上游 IGunOperator.crawl 一致），仅服务端生效；需要 Aqua Acrobatics 提供姿势 */
    public fun crawl(isCrawl: Boolean)

    public fun getDataHolder(): ShooterDataHolder

    /**
     * 服务端每 tick 调用，驱动所有枪械子系统更新。
     */
    public fun tick()

    public companion object {
        @JvmStatic
        public fun fromLivingEntity(entity: EntityLivingBase): IGunOperator = entity as IGunOperator
    }
}
