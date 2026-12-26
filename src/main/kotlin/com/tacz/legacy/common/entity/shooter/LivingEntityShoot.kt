package com.tacz.legacy.common.entity.shooter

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
import com.tacz.legacy.common.resource.GunPropertyCache
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.item.ItemStack
import net.minecraftforge.common.MinecraftForge
import com.tacz.legacy.api.entity.IGunOperator
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.items.CapabilityItemHandler
import java.util.function.Supplier

/**
 * 服务端射击逻辑。与上游 TACZ LivingEntityShoot 行为一致。
 */
public class LivingEntityShoot(
    private val shooter: EntityLivingBase,
    private val data: ShooterDataHolder,
    private val draw: LivingEntityDrawGun,
) {
    public fun shoot(pitch: Supplier<Float>, yaw: Supplier<Float>, timestamp: Long): ShootResult {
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
            val now = System.currentTimeMillis()
            var alpha = now - data.baseTimestamp - timestamp
            val isFirstTimedShoot = data.shootTimestamp < 0L && data.lastShootTimestamp < 0L
            if (isFirstTimedShoot && (alpha < -300 || alpha > 600)) {
                data.baseTimestamp = now - timestamp
                alpha = now - data.baseTimestamp - timestamp
            }
            if (alpha < -300 || alpha > 600) {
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

        data.lastShootTimestamp = data.shootTimestamp
        data.heatTimestamp = System.currentTimeMillis()
        data.shootTimestamp = timestamp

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
        return getShootCoolDown(System.currentTimeMillis() - data.baseTimestamp)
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
