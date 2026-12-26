package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.api.entity.ShootResult
import com.tacz.legacy.api.event.GunShootEvent
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.common.item.ModernKineticGunItem
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageGunShoot
import com.tacz.legacy.common.network.message.event.ServerMessageSyncBaseTimestamp
import com.tacz.legacy.common.resource.BoltType
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.GunChargeData
import com.tacz.legacy.common.resource.GunChargeType
import com.tacz.legacy.common.resource.GunPropertyCache
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.item.ItemStack
import net.minecraftforge.common.MinecraftForge
import com.tacz.legacy.api.entity.IGunOperator
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.items.CapabilityItemHandler
import java.util.function.Supplier
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 服务端射击逻辑。与上游 TACZ LivingEntityShoot 行为一致。
 */
public class LivingEntityShoot(
    private val shooter: EntityLivingBase,
    private val data: ShooterDataHolder,
    private val draw: LivingEntityDrawGun,
) {
    public fun shoot(pitch: Supplier<Float>, yaw: Supplier<Float>, timestamp: Long): ShootResult =
        shoot(pitch, yaw, timestamp, 0f, hasChargeContext = false)

    /**
     * @param chargeProgress 客户端发来的蓄力进度
     * @param hasChargeContext 请求是否带蓄力信息；不带时（其他模组调用）不检查，进度按 0 处理
     */
    public fun shoot(
        pitch: Supplier<Float>,
        yaw: Supplier<Float>,
        timestamp: Long,
        chargeProgress: Float,
        hasChargeContext: Boolean,
    ): ShootResult {
        val supplier = data.currentGunItem ?: return ShootResult.NOT_DRAW
        val currentGunItem = supplier.get()
        val iGun = currentGunItem.item as? IGun ?: return ShootResult.NOT_GUN
        val gunId = iGun.getGunId(currentGunItem)
        val gunData = GunDataAccessor.getGunData(gunId) ?: return ShootResult.ID_NOT_EXIST

        // 射击冷却检查
        if (LegacyConfigManager.server.serverShootCooldownCheck) {
            val coolDown = getShootCoolDown(timestamp)
            if (coolDown == -1L) return ShootResult.UNKNOWN_FAIL
            if (coolDown > 0) return ShootResult.COOL_DOWN
        }

        // 网络时间戳校验
        if (LegacyConfigManager.server.serverShootNetworkCheck && shooter is EntityPlayerMP) {
            val now = GunTime.nowMillis()
            var alpha = now - data.baseTimestamp - timestamp
            // 上游窗口：-300 ms ~ 300 ms + 2 个服务端 tick 时间
            val server = shooter.server
            // 最近一个已完成 tick 的耗时（tickTimeArray 在 tick 结束时写入，当前下标还是 100 tick 前的值）
            val lastTickMs = if (server != null) server.tickTimeArray[(server.tickCounter + 99) % 100] * 1.0E-6 else 50.0
            val isFirstTimedShoot = data.shootTimestamp < 0L && data.lastShootTimestamp < 0L
            if (isFirstTimedShoot && !ShotRequestValidation.isTimestampAcceptable(alpha, lastTickMs)) {
                data.rebaseTimestamp(now - timestamp)
                alpha = now - data.baseTimestamp - timestamp
            }
            if (!ShotRequestValidation.isTimestampAcceptable(alpha, lastTickMs)) {
                if (com.tacz.legacy.common.foundation.FocusedSmokeRuntime.enabled) {
                    com.tacz.legacy.TACZLegacy.logger.info(
                        "[FocusedSmoke] SHOOT_NETWORK_REJECT alphaMs={} lastTickMs={} timestamp={}", alpha, lastTickMs, timestamp,
                    )
                }
                // 时间戳偏移过大——发起双向同步握手，而不是单方面重置
                TACZNetworkHandler.sendToPlayer(ServerMessageSyncBaseTimestamp(), shooter)
                return ShootResult.NETWORK_FAIL
            }
        }

        // 检查是否正在换弹
        if (data.reloadStateType.isReloading()) return ShootResult.IS_RELOADING
        // 检查是否在切枪：服务端的切枪计时比客户端晚开始，允许 SYNC_GRACE_MS 的误差，避免幽灵射击
        if (draw.getDrawCoolDown() > SYNC_GRACE_MS) return ShootResult.IS_DRAWING
        // 检查是否在拉栓
        if (data.isBolting) return ShootResult.IS_BOLTING
        // 检查是否在奔跑
        if (data.sprintTimeS > 0) return ShootResult.IS_SPRINTING
        // 蓄力进度检查（上游 1.2.0）
        val chargeData = gunData.getChargeData(iGun.getFireMode(currentGunItem))
        if (hasChargeContext && !isChargeProgressReasonable(chargeData, chargeProgress)) return ShootResult.UNKNOWN_FAIL

        // 弹药检查
        val gunOperator = IGunOperator.fromLivingEntity(shooter)
        val needCheckAmmo = gunOperator.needCheckAmmo()
        val boltType = gunData.boltType
        val hasAmmoInBarrel = iGun.hasBulletInBarrel(currentGunItem) && boltType != BoltType.OPEN_BOLT
        val ammoCount = iGun.getCurrentAmmoCount(currentGunItem) + (if (hasAmmoInBarrel) 1 else 0)
        val useInventoryAmmo = iGun.useInventoryAmmo(currentGunItem)
        val hasInventoryAmmo = iGun.hasInventoryAmmo(shooter, currentGunItem, needCheckAmmo) || hasAmmoInBarrel

        val noAmmo = (useInventoryAmmo && !hasInventoryAmmo) || (!useInventoryAmmo && ammoCount < 1)
        if (noAmmo) return ShootResult.NO_AMMO

        // 过热检查
        if (gunData.hasHeatData && iGun.isOverheatLocked(currentGunItem)) return ShootResult.OVERHEATED

        // 膛内子弹检查（手动拉栓枪）
        if (boltType == BoltType.MANUAL_ACTION && !hasAmmoInBarrel) return ShootResult.NEED_BOLT

        // 闭膛上膛逻辑
        if (boltType == BoltType.CLOSED_BOLT && !hasAmmoInBarrel) {
            if (useInventoryAmmo) {
                consumeAmmoFromPlayer(currentGunItem, 1, needCheckAmmo)
            } else {
                iGun.reduceCurrentAmmoCount(currentGunItem)
            }
            iGun.setBulletInBarrel(currentGunItem, true)
        }

        val logicalSide = if (shooter.world.isRemote) Side.CLIENT else Side.SERVER
        val shootEvent = GunShootEvent(shooter, currentGunItem, logicalSide)
        if (MinecraftForge.EVENT_BUS.post(shootEvent)) return ShootResult.FORGE_EVENT_CANCEL

        if (!shooter.world.isRemote) {
            TACZNetworkHandler.sendToTrackingEntity(ServerMessageGunShoot(shooter.entityId, currentGunItem), shooter)
        }

        // 合理性检查要用上一发之后的蓄力进度与时间，所以先检查再更新
        data.lastShootTimestamp = data.shootTimestamp
        data.heatTimestamp = GunTime.nowMillis()
        data.shootTimestamp = timestamp
        data.chargeProgress = validateChargeProgress(chargeData, chargeProgress, hasChargeContext)

        // 与上游 ModernKineticGunItem.shoot 相同：有 shoot 脚本时交给脚本，否则执行默认的 shootOnce。
        // 默认路径和脚本路径共用同一份 shootOnce（点射每一发都单独计热量、扣弹药）
        val api = TACZGunScriptAPI.create(shooter, data, currentGunItem, pitch, yaw)
        val shootFunc = GunScriptHooks.find(gunData, "shoot")
        if (shootFunc != null) {
            // 脚本出错时不再继续射击，只记录日志，避免服务端崩溃
            GunScriptHooks.run(gunData, "shoot", {}) {
                shootFunc.call(org.luaj.vm2.lib.jse.CoerceJavaToLua.coerce(api))
            }
        } else {
            api.shootOnce(api.isShootingNeedConsumeAmmo())
        }

        return ShootResult.SUCCESS
    }

    public companion object {
        /**
         * 客户端与服务端计时起点之差的容许量（毫秒）。服务端在收到请求后的下一个 tick（≤50ms）才开始计时，
         * 再加上网络抖动，取两个 tick。
         */
        public const val SYNC_GRACE_MS: Long = 100L
    }

    /**
     * 简单校验（上游 isChargeProgressReasonable）：服务端不追踪扳机按住状态，
     * 只拒绝低于开火阈值、或超过“从上一发起一直按住蓄力”理论上能达到的进度。
     */
    internal fun isChargeProgressReasonable(chargeData: GunChargeData?, chargeProgress: Float): Boolean {
        val tolerance = 0.001f
        if (!chargeProgress.isFinite()) return false
        if (chargeData == null) return abs(chargeProgress) <= tolerance
        if (chargeProgress < -tolerance) return false
        val minimumProgress = min(chargeData.fireThreshold, chargeData.maxCharge)
        if (chargeProgress + tolerance < minimumProgress) return false
        return chargeProgress <= getMaxReasonableChargeProgress(chargeData) + tolerance
    }

    private fun getMaxReasonableChargeProgress(chargeData: GunChargeData): Float {
        // 预留 4 tick 余量，容忍网络抖动和两端调度偏差
        val extraTicks = 4f
        val startProgress = getChargeProgressAfterLastFire(chargeData)
        val elapsedTicks = max(getChargeElapsedMillis() / 50f, 0f) + extraTicks
        val maxProgress = startProgress + elapsedTicks * max(chargeData.increasePerTick, 0f)
        return min(maxProgress, chargeData.maxCharge)
    }

    private fun getChargeProgressAfterLastFire(chargeData: GunChargeData): Float {
        if (data.shootTimestamp < 0) return 0f
        // delay 蓄力在客户端开火后总是清零
        if (chargeData.type == GunChargeType.DELAY) return 0f
        return max(0f, data.chargeProgress - chargeData.decreaseOnFire)
    }

    private fun getChargeElapsedMillis(): Long {
        val now = GunTime.nowMillis()
        if (data.shootTimestamp >= 0) {
            return now - (data.baseTimestamp + data.shootTimestamp)
        }
        if (data.drawTimestamp >= 0) {
            return now - data.drawTimestamp
        }
        return 0L
    }

    private fun validateChargeProgress(chargeData: GunChargeData?, chargeProgress: Float, hasChargeContext: Boolean): Float {
        if (!hasChargeContext || !chargeProgress.isFinite() || chargeData == null) return 0f
        return chargeProgress.coerceIn(0f, chargeData.maxCharge)
    }

    /**
     * 从射击者背包消耗弹药。
     * @return 实际消耗的弹药数量
     */
    private fun consumeAmmoFromPlayer(gunItem: ItemStack, neededAmount: Int, needCheckAmmo: Boolean = true): Int {
        val gunItemObj = gunItem.item
        if (gunItemObj !is ModernKineticGunItem) return 0
        // 创造模式不消耗弹药（与上游 TACZ 一致）
        if (!needCheckAmmo) return neededAmount
        if (gunItemObj.useDummyAmmo(gunItem)) {
            val dummy = gunItemObj.getDummyAmmoAmount(gunItem)
            val consume = minOf(dummy, neededAmount)
            gunItemObj.setDummyAmmoAmount(gunItem, dummy - consume)
            return consume
        }
        val handler = shooter.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null) ?: return 0
        return gunItemObj.findAndExtractInventoryAmmo(handler, gunItem, neededAmount)
    }

    /**
     * 以当前时间戳查询射击冷却。
     */
    public fun getShootCoolDown(): Long {
        return getShootCoolDown(GunTime.nowMillis() - data.baseTimestamp)
    }

    /**
     * 根据指定 timestamp 查询射击冷却。
     */
    public fun getShootCoolDown(timestamp: Long): Long {
        val supplier = data.currentGunItem ?: return 0L
        val currentGunItem = supplier.get()
        val iGun = currentGunItem.item as? IGun ?: return 0L
        val gunId = iGun.getGunId(currentGunItem)
        val gunData = GunDataAccessor.getGunData(gunId) ?: return -1L
        val fireMode = iGun.getFireMode(currentGunItem)
        val interval = timestamp - data.shootTimestamp

        val shootInterval = if (fireMode == FireMode.BURST) {
            gunData.getBurstMinIntervalMs()
        } else {
            // 开火模式调整 + 配件射速修改 + 过热射速系数（上游 GunData.getShootInterval）
            GunPropertyCache.shootIntervalMs(currentGunItem, iGun, gunId, gunData)
        }

        var coolDown = shootInterval - interval
        coolDown -= 5 // 5ms window
        return if (coolDown < 0) 0L else coolDown
    }
}
