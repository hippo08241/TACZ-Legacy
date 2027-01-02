package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.event.GunFireEvent
import com.tacz.legacy.api.event.GunFirePostEvent
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.api.util.LuaEntityAccessor
import com.tacz.legacy.api.util.LuaNbtAccessor
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.entity.EntityKineticBullet
import com.tacz.legacy.common.item.ModernKineticGunItem
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageGunFire
import com.tacz.legacy.common.network.message.event.ServerMessageGunFirePost
import com.tacz.legacy.common.resource.*
import com.tacz.legacy.sound.SoundManager
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.item.ItemStack
import net.minecraft.network.play.server.SPacketEntityVelocity
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.Vec3d
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.relauncher.Side
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaFunction
import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaValue
import org.luaj.vm2.lib.jse.CoerceJavaToLua
import java.util.function.BooleanSupplier
import java.util.function.Supplier

/**
 * 枪械数据脚本 API。与上游 TACZ ModernKineticGunScriptAPI 行为 1:1 对齐。
 * 脚本通过本 API 执行射击、弹药操作、换弹、拉栓、过热等全部逻辑。
 *
 * 所有公共方法都直接暴露给 Lua 脚本，不允许吞异常。
 */
@Suppress("unused") // Lua scripts call these methods via reflection
internal class TACZGunScriptAPI {
    lateinit var shooter: EntityLivingBase
    lateinit var dataHolder: ShooterDataHolder
    lateinit var itemStack: ItemStack
    var pitchSupplier: Supplier<Float>? = null
    var yawSupplier: Supplier<Float>? = null

    private var iGun: IGun? = null
    private var gunData: GunCombatData? = null
    private var scriptParamTable: LuaTable? = null

    fun initGunItem() {
        val item = itemStack.item
        if (item is IGun) {
            iGun = item
            val id = item.getGunId(itemStack)
            gunData = GunDataAccessor.getGunData(id)
            val params = gunData?.scriptParams
            if (params != null) {
                val t = LuaTable()
                for ((k, v) in params) {
                    t.set(k, CoerceJavaToLua.coerce(v))
                }
                scriptParamTable = t
            }
        } else {
            iGun = null
            gunData = null
            scriptParamTable = null
        }
    }

    // =====================================================================
    // 射击
    // =====================================================================

    /**
     * 执行一次完整的射击，与上游 ModernKineticGunScriptAPI.shootOnce 一致：
     * 散布、枪声距离、弹速、弹丸数在扣扳机时按已装配件与开火模式（[GunPropertyCache]）算好，再交给脚本的 modify_property 修改，
     * 连发的每一发再单独判定、扣弹、计热量、生成子弹。
     */
    fun shootOnce(consumeAmmo: Boolean) {
        val gun = iGun ?: return
        val data = gunData ?: return
        val props = GunPropertyCache.of(itemStack, gun, gun.getGunId(itemStack), data) ?: return

        // 散布：当前姿态的散布 × 过热散布系数
        val heatMax = if (data.hasHeatData) modifyProperty(GunPropertyScripts.MAX_HEAT, data.heatMax) else data.heatMax
        val inaccuracy = modifyProperty(
            GunPropertyScripts.INACCURACY, TACZGunPropertyResolver.resolveInaccuracy(shooter, props, itemStack, gun, data, heatMax),
        ).coerceAtLeast(0f)
        // 是否用消音音效由射手的客户端决定，所以脚本只能改距离
        val soundDistance = modifyProperty(GunPropertyScripts.SOUND_DISTANCE, props.soundDistance)
        // 倍率在扣扳机时确定，连发的每一发都相同（上游 shootOnce）
        val damageMultiplier = shotDamageMultiplier
        val ammoSpeed = modifyProperty(GunPropertyScripts.AMMO_SPEED, props.ammoSpeed)
        val processedSpeed = (props.processedSpeed(ammoSpeed) * projectileSpeedMultiplier).coerceAtLeast(0f)
        val bulletAmount = modifyProperty(GunPropertyScripts.BULLET_AMOUNT, TACZBulletSpreadResolver.resolveBulletAmount(itemStack, gun, data))

        val fireMode = gun.getFireMode(itemStack)
        val cycles = modifyProperty(GunPropertyScripts.BURST_COUNT, if (fireMode == FireMode.BURST) data.burstCount.coerceAtLeast(1) else 1)
        val period = modifyProperty(GunPropertyScripts.BURST_SHOOT_INTERVAL, if (fireMode == FireMode.BURST) data.getBurstShootIntervalMs() else 1L)

        var burstIndex = 0
        BurstFireTaskScheduler.addCycleTask(BooleanSupplier {
            performSingleFire(consumeAmmo, props, inaccuracy, soundDistance, processedSpeed, bulletAmount, damageMultiplier, burstIndex++)
        }, period, cycles)
    }

    private fun <T : Any> modifyProperty(id: String, original: T): T =
        GunPropertyScripts.modify(dataHolder, itemStack, shooter, id, original)

    /** 上游 applyRecoilPush：沿射击方向的反方向推动玩家（骑乘时不推动） */
    private fun applyRecoilPush(props: GunPropertyCache, bulletAmount: Int, pitch: Float, yaw: Float) {
        val recoilPush = props.recoilPush ?: return
        val player = shooter as? EntityPlayer ?: return
        if (player.isRiding) return
        val crawling = dataHolder.isCrawling
        val onGround = player.onGround || crawling
        val strength = recoilPush.finalStrength(onGround, player.isSneaking, crawling, bulletAmount)
        if (strength <= 0.0) return
        val push = Vec3d.fromPitchYaw(pitch, yaw).scale(-strength)
        player.motionX += push.x
        player.motionY += push.y
        player.motionZ += push.z
        (player as? EntityPlayerMP)?.connection?.sendPacket(SPacketEntityVelocity(player))
    }

    private fun performSingleFire(
        consumeAmmo: Boolean,
        props: GunPropertyCache,
        inaccuracy: Float,
        soundDistance: Int,
        processedSpeed: Float,
        bulletAmount: Int,
        damageMultiplier: Float,
        burstIndex: Int,
    ): Boolean {
        // 1.12 的 isDead 要到尸体消失才为 true；上游 isDeadOrDying 看的是生命值
        if (!shooter.isEntityAlive || shooter.heldItemMainhand !== itemStack || shooter.heldItemMainhand.isEmpty) {
            return false
        }
        val gun = iGun ?: return false
        val data = gunData ?: return false

        val logicalSide = if (shooter.world.isRemote) Side.CLIENT else Side.SERVER
        val fireEvent = GunFireEvent(shooter, itemStack, logicalSide)
        if (MinecraftForge.EVENT_BUS.post(fireEvent)) return true

        if (!shooter.world.isRemote) {
            TACZNetworkHandler.sendToTrackingEntity(ServerMessageGunFire(shooter.entityId, itemStack), shooter)
        }

        if (consumeAmmo) {
            if (!reduceAmmoOnce()) {
                return false
            }
        }

        // 过热处理：检查脚本是否定义了 handle_shoot_heat
        if (data.hasHeatData) {
            val heatFunc = GunScriptHooks.find(data, "handle_shoot_heat")
            if (heatFunc != null) {
                GunScriptHooks.run(data, "handle_shoot_heat", { handleShootHeat() }) {
                    heatFunc.call(CoerceJavaToLua.coerce(this))
                }
            } else {
                handleShootHeat()
            }
        }

        // 生成子弹
        if (!shooter.world.isRemote) {
            val bulletData = data.bulletData
            val gunId = gun.getGunId(itemStack)
            val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
            val gunDisplayId = TACZGunPackPresentation.resolveGunDisplayId(snapshot, gunId)
                ?: DefaultAssets.DEFAULT_GUN_DISPLAY_ID
            val ammoId = data.ammoId ?: DefaultAssets.EMPTY_AMMO_ID

            if (soundDistance > 0) {
                val soundKey = if (Tweaks.isOn { forceFirstPersonShootingSound }) {
                    if (props.useSilenceSound) SoundManager.SILENCE_SOUND else SoundManager.SHOOT_SOUND
                } else {
                    if (props.useSilenceSound) SoundManager.SILENCE_3P_SOUND else SoundManager.SHOOT_3P_SOUND
                }
                SoundManager.sendSoundToNearby(
                    shooter, soundDistance, gunId, gunDisplayId, soundKey,
                    0.8f, 0.9f + shooter.world.rand.nextFloat() * 0.125f,
                )
            }

            val pitchVal = pitchSupplier?.get() ?: shooter.rotationPitch
            val yawVal = yawSupplier?.get() ?: shooter.rotationYaw
            applyRecoilPush(props, bulletAmount, pitchVal, yawVal)

            for (i in 0 until bulletAmount) {
                val isTracer = bulletData.hasTracerAmmo() && nextBulletIsTracer(bulletData.tracerCountInterval)
                val bullet = EntityKineticBullet(
                    shooter.world, shooter, bulletData, gunId, gunDisplayId, ammoId, isTracer,
                )
                bullet.applyGunProperties(props, bulletData)
                bullet.applyShotgunDamageSpread(bulletAmount)
                bullet.setShotDamageMultiplier(damageMultiplier)
                bullet.rules?.let { rules ->
                    rules.burstIndex = burstIndex
                    rules.pelletIndex = i
                    rules.silenced = props.useSilenceSound
                }
                TACZBulletSpreadResolver.applySpread(
                    shooter = shooter,
                    dataHolder = dataHolder,
                    gunItem = itemStack,
                    gunData = data,
                    bullet = bullet,
                    bulletIndex = i,
                    processedSpeed = processedSpeed,
                    inaccuracy = inaccuracy,
                    pitch = pitchVal,
                    yaw = yawVal,
                    scriptApi = this,
                )
                shooter.world.spawnEntity(bullet)
            }
            // 仅成功击发才发布后置事件并通知旁观客户端（上游 GunFirePostEvent）
            MinecraftForge.EVENT_BUS.post(GunFirePostEvent(shooter, itemStack, Side.SERVER))
            TACZNetworkHandler.sendToTrackingEntity(ServerMessageGunFirePost(shooter.entityId, itemStack), shooter)
        }
        return true
    }

    // =====================================================================
    // 弹药操作
    // =====================================================================

    fun reduceAmmoOnce(): Boolean {
        val gun = iGun ?: return false
        val data = gunData ?: return false
        val boltType = data.boltType
        val hasAmmoInBarrel = gun.hasBulletInBarrel(itemStack) && boltType != BoltType.OPEN_BOLT
        val useInv = gun.useInventoryAmmo(itemStack)
        val hasInvAmmo = if (useInv) gun.hasInventoryAmmo(shooter, itemStack, isReloadingNeedConsumeAmmo()) else false
        val noAmmo = if (useInv) !hasInvAmmo else gun.getCurrentAmmoCount(itemStack) < 1

        return when (boltType) {
            BoltType.MANUAL_ACTION -> {
                if (!hasAmmoInBarrel) return false
                gun.setBulletInBarrel(itemStack, false)
                true
            }
            BoltType.CLOSED_BOLT -> {
                if (!noAmmo) {
                    if (useInv) return consumeAmmoFromPlayer(1) == 1
                    gun.reduceCurrentAmmoCount(itemStack)
                    return true
                }
                if (!hasAmmoInBarrel) return false
                gun.setBulletInBarrel(itemStack, false)
                true
            }
            BoltType.OPEN_BOLT -> {
                if (noAmmo) return false
                if (useInv) return consumeAmmoFromPlayer(1) == 1
                gun.reduceCurrentAmmoCount(itemStack)
                true
            }
        }
    }

    fun consumeAmmoFromPlayer(neededAmount: Int): Int {
        val gunItem = itemStack.item as? ModernKineticGunItem ?: return 0
        if (gunItem.useInventoryAmmo(itemStack) && !isReloadingNeedConsumeAmmo()) {
            return neededAmount
        }
        if (gunItem.useDummyAmmo(itemStack)) {
            val dummy = gunItem.getDummyAmmoAmount(itemStack)
            val consume = minOf(dummy, neededAmount)
            gunItem.setDummyAmmoAmount(itemStack, dummy - consume)
            return consume
        }
        return gunItem.extractCarriedAmmo(shooter, itemStack, neededAmount)
    }

    fun isShootingNeedConsumeAmmo(): Boolean {
        return com.tacz.legacy.api.entity.IGunOperator.fromLivingEntity(shooter)?.consumesAmmoOrNot() != false
    }

    /** 上游：创造模式或无限备弹的枪换弹时不消耗备弹 */
    fun isReloadingNeedConsumeAmmo(): Boolean {
        return com.tacz.legacy.api.entity.IGunOperator.fromLivingEntity(shooter)?.needCheckAmmo() != false &&
            gunData?.isReloadInfinite != true
    }

    fun getNeededAmmoAmount(): Int {
        val gun = iGun ?: return 0
        val maxAmmo = LegacyGunRefitRuntime.computeAmmoCapacity(itemStack)
        if (Tweaks.discardsMagazine(gun.getGunId(itemStack))) {
            return maxAmmo
        }
        return maxAmmo - gun.getCurrentAmmoCount(itemStack)
    }

    fun getAmmoAmount(): Int = iGun?.getCurrentAmmoCount(itemStack) ?: 0

    fun getMaxAmmoCount(): Int = LegacyGunRefitRuntime.computeAmmoCapacity(itemStack)

    fun getMagExtentLevel(): Int {
        val gun = iGun ?: return 0
        val attachmentId = gun.getAttachmentId(itemStack, AttachmentType.EXTENDED_MAG)
        return GunDataAccessor.getAttachmentExtendedMagLevel(attachmentId, gun.getGunId(itemStack)).coerceIn(0, 3)
    }

    fun hasAmmoToConsume(): Boolean {
        if (!isReloadingNeedConsumeAmmo()) return true
        val gun = iGun ?: return false
        if (gun.useDummyAmmo(itemStack)) return gun.getDummyAmmoAmount(itemStack) > 0
        return gun.hasInventoryAmmo(shooter, itemStack, true)
    }

    fun putAmmoInMagazine(amount: Int): Int {
        if (amount < 0) return 0
        val gun = iGun ?: return amount
        val maxAmmo = LegacyGunRefitRuntime.computeAmmoCapacity(itemStack)
        val currentAmmo = gun.getCurrentAmmoCount(itemStack)
        val newAmmo = currentAmmo + amount
        if (maxAmmo < newAmmo) {
            gun.setCurrentAmmoCount(itemStack, maxAmmo)
            return newAmmo - maxAmmo
        }
        gun.setCurrentAmmoCount(itemStack, newAmmo)
        return 0
    }

    fun removeAmmoFromMagazine(amount: Int): Int {
        if (amount < 0) return 0
        val gun = iGun ?: return 0
        val currentAmmo = gun.getCurrentAmmoCount(itemStack)
        if (currentAmmo < amount) {
            gun.setCurrentAmmoCount(itemStack, 0)
            return currentAmmo
        }
        gun.setCurrentAmmoCount(itemStack, currentAmmo - amount)
        return amount
    }

    fun getAmmoCountInMagazine(): Int = iGun?.getCurrentAmmoCount(itemStack) ?: 0

    /**
     * 按数量卸弹（上游 unloadAmmo(barrel, amount)）：优先放回同种弹药的弹药盒，再放回背包，剩下的掉落。
     * 仅在服务端结算，不会再次触发 unload_ammo 回调。
     *
     * @param barrel 0 保留膛内，1 卸出膛内
     * @param amount 弹匣卸出数量（不含膛内）；0 保留弹匣，-1 清空弹匣
     * @return 实际卸出的总数（含膛内）；无效取值、背包直读或客户端调用返回 0
     */
    fun unloadAmmo(barrel: Int, amount: Int): Int {
        if ((barrel != 0 && barrel != 1) || amount < -1) return 0
        val gun = iGun ?: return 0
        val data = gunData ?: return 0
        return LivingEntityUnload.unloadAmmo(shooter, itemStack, gun, data, barrel == 1, amount)
    }

    fun hasAmmoInBarrel(): Boolean {
        val data = gunData ?: return false
        return data.boltType != BoltType.OPEN_BOLT && (iGun?.hasBulletInBarrel(itemStack) == true)
    }

    fun setAmmoInBarrel(ammoInBarrel: Boolean) {
        iGun?.setBulletInBarrel(itemStack, ammoInBarrel)
    }

    fun useInventoryAmmo(): Boolean = iGun?.useInventoryAmmo(itemStack) ?: false

    // =====================================================================
    // 时间与射击间隔
    // =====================================================================

    fun getShootInterval(): Long {
        val data = gunData ?: return 0L
        val fireMode = iGun?.getFireMode(itemStack) ?: return 0L
        val coolDown = if (fireMode == FireMode.BURST) {
            (data.burstMinInterval * 1000f).toLong()
        } else {
            val gun = iGun ?: return 0L
            GunPropertyCache.shootIntervalMs(itemStack, gun, gun.getGunId(itemStack), data)
        }
        return (coolDown - 5).coerceAtLeast(0L)
    }

    /** 上次射击的时间；切枪后为 -1（上游：未射击过时不加 baseTimestamp）。 */
    fun getLastShootTimestamp(): Long {
        if (dataHolder.lastShootTimestamp == ShooterDataHolder.NOT_SHOT) return -1L
        return dataHolder.lastShootTimestamp + dataHolder.baseTimestamp
    }

    /** 当前枪械时间（毫秒），单人游戏暂停时不前进；不是 Unix 时间戳 */
    fun getCurrentTimestamp(): Long = GunTime.nowMillis()

    /** 真实系统时间（Unix 毫秒时间戳），不受游戏暂停影响 */
    fun getRealSystemTimestamp(): Long = System.currentTimeMillis()

    fun adjustShootInterval(alpha: Long) {
        dataHolder.shootTimestamp += alpha
    }

    fun adjustReloadTime(alpha: Long) {
        dataHolder.reloadTimestamp -= alpha
    }

    fun adjustBoltTime(alpha: Long) {
        dataHolder.boltTimestamp -= alpha
    }

    fun getAimingProgress(): Float = dataHolder.aimingProgress

    // ---- 蓄力（上游 1.2.0）----

    private var shotDamageMultiplier: Float = 1f
    private var projectileSpeedMultiplier: Float = 1f

    private fun currentChargeData(): com.tacz.legacy.common.resource.GunChargeData? {
        val gun = iGun ?: return null
        return gunData?.getChargeData(gun.getFireMode(itemStack))
    }

    /** 本次射击的蓄力进度，只在射击流程中有意义 */
    fun getChargeProgress(): Float = dataHolder.chargeProgress

    /** 当前开火模式是否有蓄力配置 */
    fun hasChargeData(): Boolean = currentChargeData() != null

    /** 当前开火模式的最大蓄力 */
    fun getMaxCharge(): Float = currentChargeData()?.maxCharge ?: 0f

    /** 当前开火模式的开火阈值 */
    fun getFireThreshold(): Float = currentChargeData()?.fireThreshold ?: 0f

    /** 本次射击蓄力进度 / 最大蓄力（0~1），只在射击流程中有意义 */
    fun getChargeRatio(): Float {
        val maxCharge = getMaxCharge()
        if (maxCharge <= 0f) return 0f
        return (getChargeProgress() / maxCharge).coerceIn(0f, 1f)
    }

    /** 本次射击的额外伤害倍率（0~256），在 shootOnce 前设置 */
    fun setShotDamageMultiplier(multiplier: Float) {
        shotDamageMultiplier = clampMultiplier(multiplier)
    }

    fun getShotDamageMultiplier(): Float = shotDamageMultiplier

    /** 本次射击的额外弹速倍率（0~256），在 shootOnce 前设置 */
    fun setProjectileSpeedMultiplier(multiplier: Float) {
        projectileSpeedMultiplier = clampMultiplier(multiplier)
    }

    fun getProjectileSpeedMultiplier(): Float = projectileSpeedMultiplier

    private fun clampMultiplier(multiplier: Float): Float = if (multiplier.isNaN()) 0f else multiplier.coerceIn(0f, 256f)

    fun getReloadStateType(): Int = dataHolder.reloadStateType.ordinal

    fun getFireMode(): Int = (iGun?.getFireMode(itemStack) ?: FireMode.UNKNOWN).ordinal

    // =====================================================================
    // 换弹时间
    // =====================================================================

    fun getReloadTime(): Long {
        if (dataHolder.reloadTimestamp == -1L) return 0L
        return GunTime.nowMillis() - dataHolder.reloadTimestamp
    }

    // =====================================================================
    // 拉栓时间
    // =====================================================================

    fun getBoltTime(): Long {
        if (!dataHolder.isBolting) return 0L
        return GunTime.nowMillis() - dataHolder.boltTimestamp
    }

    // =====================================================================
    // 脚本数据缓存
    // =====================================================================

    fun cacheScriptData(luaValue: LuaValue) {
        dataHolder.scriptData = luaValue
    }

    fun getCachedScriptData(): LuaValue {
        return dataHolder.scriptData as? LuaValue ?: LuaValue.NIL
    }

    fun getScriptParams(): LuaTable {
        return scriptParamTable ?: LuaTable()
    }

    // =====================================================================
    // 异步任务
    // =====================================================================

    /** 任务由服务器 tick 直接驱动：脚本出错或射手已经换枪时取消任务，不能让错误传到服务器 tick（上游 GunScriptGuard） */
    fun safeAsyncTask(value: LuaValue, delayMs: Long, periodMs: Long, cycles: Int) {
        val func = value.checkfunction()
        val data = gunData ?: return
        val gunId = iGun?.getGunId(itemStack) ?: return
        BurstFireTaskScheduler.addCycleTask(
            BooleanSupplier {
                isHolding(gunId) && GunScriptHooks.run(data, "safe_async_task", { false }) { func.call().checkboolean() }
            },
            delayMs, periodMs, cycles,
        )
    }

    private fun isHolding(gunId: ResourceLocation): Boolean =
        listOf(dataHolder.currentGunItem?.get(), shooter.heldItemMainhand).all { stack ->
            stack != null && (stack.item as? IGun)?.getGunId(stack) == gunId
        }

    // =====================================================================
    // 过热系统
    // =====================================================================

    fun handleShootHeat() {
        val data = gunData ?: return
        if (!data.hasHeatData) return
        val gun = iGun ?: return
        val newHeat = (gun.getHeatAmount(itemStack) + data.heatPerShot).coerceAtMost(data.heatMax)
        gun.setHeatAmount(itemStack, newHeat)
        if (newHeat >= data.heatMax) {
            gun.setOverheatLocked(itemStack, true)
        }
    }

    fun setHeatAmount(amount: Float) {
        iGun?.setHeatAmount(itemStack, amount)
    }

    fun getHeatAmount(): Float = iGun?.getHeatAmount(itemStack) ?: 0f

    fun hasHeatData(): Boolean = gunData?.hasHeatData == true

    private fun heatData(): GunCombatData? = gunData?.takeIf { it.hasHeatData }

    fun getHeatMinRpm(): Float = heatData()?.heatMinRpmModifier ?: 0f
    fun getHeatMaxRpm(): Float = heatData()?.heatMaxRpmModifier ?: 0f
    fun getHeatMinInaccuracy(): Float = heatData()?.heatMinInaccuracy ?: 0f
    fun getHeatMaxInaccuracy(): Float = heatData()?.heatMaxInaccuracy ?: 0f

    fun getHeatMax(): Float = heatData()?.heatMax ?: 0f
    fun getHeatPerShot(): Float = heatData()?.heatPerShot ?: 0f

    fun isOverheatLocked(): Boolean = iGun?.isOverheatLocked(itemStack) == true

    fun setOverheatLocked(locked: Boolean) {
        iGun?.setOverheatLocked(itemStack, locked)
    }

    fun getOverheatTime(): Long = heatData()?.heatOverHeatTimeMs ?: 0L
    fun getCoolingDelay(): Long = heatData()?.heatCoolingDelayMs ?: 0L

    fun calcHeatReduction(heatTimestamp: Long): Float {
        val data = gunData ?: return 0f
        if (!data.hasHeatData) return 0f
        return ((GunTime.nowMillis() - heatTimestamp).toFloat() / 10000f) * data.heatCoolingMultiplier
    }

    // =====================================================================
    // Bolt
    // =====================================================================

    fun getBoltByInt(): Int {
        return when (gunData?.boltType) {
            BoltType.MANUAL_ACTION -> 1
            BoltType.CLOSED_BOLT -> 2
            BoltType.OPEN_BOLT -> 3
            else -> 0
        }
    }

    fun getBolt(): String = (gunData?.boltType ?: BoltType.OPEN_BOLT).name

    // =====================================================================
    // 配件
    // =====================================================================

    fun getAttachment(type: String): String {
        val gun = iGun ?: return DefaultAssets.EMPTY_AMMO_ID.toString()
        val attachmentType = runCatching { AttachmentType.valueOf(type.uppercase()) }.getOrNull()
            ?: return DefaultAssets.EMPTY_AMMO_ID.toString()
        return gun.getAttachmentId(itemStack, attachmentType).toString()
    }

    // =====================================================================
    // 其他数据
    // =====================================================================

    private val nbtAccessor: LuaNbtAccessor? by lazy { LuaNbtAccessor.from(itemStack) }
    private val entityAccessor: LuaEntityAccessor by lazy { LuaEntityAccessor(shooter) }

    /** 枪械物品的 NBT。除非要保存数据，不应该频繁调用 */
    fun getNbt(): LuaNbtAccessor? = nbtAccessor

    /** 给射手发消息、读取生命值等 */
    fun getEntityUtil(): LuaEntityAccessor = entityAccessor

    /** 按已装配件和开火模式算好的数值（上游 getCachedProperty）。结构复杂的项目（伤害表、散布等）上游没有定义行为，这里返回 nil */
    fun getCachedProperty(id: String): LuaValue {
        val gun = iGun ?: return LuaValue.NIL
        val props = GunPropertyCache.of(itemStack, gun, gun.getGunId(itemStack), gunData ?: return LuaValue.NIL) ?: return LuaValue.NIL
        return when (id) {
            "ads" -> CoerceJavaToLua.coerce(props.aimTimeS)
            GunPropertyScripts.AMMO_SPEED -> CoerceJavaToLua.coerce(props.ammoSpeed)
            GunPropertyScripts.ARMOR_IGNORE -> CoerceJavaToLua.coerce(props.armorIgnore)
            GunPropertyScripts.EFFECTIVE_RANGE -> CoerceJavaToLua.coerce(props.effectiveRange)
            GunPropertyScripts.HEAD_SHOT -> CoerceJavaToLua.coerce(props.headShotMultiplier)
            GunPropertyScripts.KNOCKBACK -> CoerceJavaToLua.coerce(props.knockback)
            GunPropertyScripts.PIERCE -> CoerceJavaToLua.coerce(props.pierce)
            "rpm" -> CoerceJavaToLua.coerce(props.rpm)
            "weight_modifier" -> CoerceJavaToLua.coerce(props.weight)
            in COMPLEX_PROPERTIES -> LuaValue.NIL
            else -> throw LuaError("unknown gun property: $id")
        }
    }

    // =====================================================================
    // 内部工具
    // =====================================================================

    private fun nextBulletIsTracer(tracerCountInterval: Int): Boolean {
        dataHolder.shootCount++
        if (tracerCountInterval == -1) return false
        return dataHolder.shootCount % (tracerCountInterval + 1) == 0
    }

    companion object {
        private val COMPLEX_PROPERTIES: Set<String> = setOf(
            GunPropertyScripts.DAMAGE, GunPropertyScripts.INACCURACY, "explosion", "movement_speed", "ignite", "recoil_push", "recoil", "silence",
        )

        fun resolveScript(gunData: GunCombatData): LuaTable? {
            val scriptId = gunData.scriptId ?: return null
            return TACZDataScriptManager.getScript(scriptId)
        }

        fun checkFunction(table: LuaTable, name: String): LuaFunction? {
            val value = table.get(name)
            if (value.isfunction()) return value as LuaFunction
            if (value.isnil()) return null
            throw LuaError("bad argument: function or nil expected, got ${value.typename()}")
        }

        fun create(
            shooter: EntityLivingBase,
            dataHolder: ShooterDataHolder,
            gunItem: ItemStack,
            pitch: Supplier<Float>? = null,
            yaw: Supplier<Float>? = null,
        ): TACZGunScriptAPI {
            val api = TACZGunScriptAPI()
            api.shooter = shooter
            api.dataHolder = dataHolder
            api.itemStack = gunItem
            api.pitchSupplier = pitch
            api.yawSupplier = yaw
            api.initGunItem()
            return api
        }
    }
}
