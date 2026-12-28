package com.tacz.legacy.client.model.functional

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.client.gameplay.ClientAimingProgress
import com.tacz.legacy.client.event.FirstPersonFovHooks
import com.tacz.legacy.client.resource.pojo.display.gun.Rangefinder
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.entity.BulletBlockRayTrace
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.GunPropertyCache
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.MathHelper
import net.minecraft.util.math.Vec3d
import net.minecraft.world.World
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.joml.Matrix4f
import org.joml.Vector4f
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/**
 * 瞄具测距仪与弹着点预测（上游 1.2.0 RangefinderManager）。
 * 只在本地玩家开镜时测量，按配置的间隔刷新；弹着点预测只对准实体时显示。
 */
@SideOnly(Side.CLIENT)
internal object RangefinderManager {
    private const val MISS_TEXT = "---"
    private const val MIN_AIMING_PROGRESS = 0.9f
    private const val MILLIS_PER_TICK = 50L
    private const val ENTITY_XZ_EXPAND = 0.25

    /** 竖直方向放宽很多：瞄准点为补偿下坠抬高到目标上方时仍能测到目标 */
    private const val ENTITY_Y_EXPAND = 8.0

    /** 原版射线检测最多走 200 格边界，测距更远，需要分段 */
    private const val BLOCK_TRACE_SEGMENT = 100.0

    /** 无法换算时，按上游的固定比例估算 */
    private const val FALLBACK_HALF_HEIGHT = 80f

    private var currentConfig: Rangefinder? = null
    private var lastUpdateTimestamp = 0L
    private var lastRefreshTick = 2
    private var text = MISS_TEXT
    private var showImpactPrediction = false

    /** 弹着点在屏幕上的竖直位置：0 为准星，1 为屏幕下边缘 */
    @JvmStatic
    var impactProjectionY: Float = 0f
        private set

    @JvmStatic
    var impactPredictionColor: Int = -1
        private set

    @JvmStatic
    var impactPredictionScale: Float = 1f
        private set

    /** 渲染文字前设置当前文字的测距配置，结束后设回 null */
    @JvmStatic
    fun setCurrentConfig(config: Rangefinder?) {
        currentConfig = config
    }

    @JvmStatic
    fun getText(stack: ItemStack?): String {
        val config = currentConfig ?: return ""
        val player = Minecraft.getMinecraft().player
        if (player == null || stack == null || stack.isEmpty) {
            lastUpdateTimestamp = 0L
            clearResult()
            return MISS_TEXT
        }
        val refreshTick = config.refreshTick
        if (lastUpdateTimestamp != 0L && refreshTick == lastRefreshTick && GunTime.isWithin(lastUpdateTimestamp, refreshTick * MILLIS_PER_TICK)) {
            return text
        }
        lastUpdateTimestamp = GunTime.nowMillis()
        lastRefreshTick = refreshTick
        updateResult(player, stack, config)
        return text
    }

    @JvmStatic
    fun shouldRenderImpactPrediction(): Boolean {
        if (showImpactPrediction) {
            showImpactPrediction = Minecraft.getMinecraft().player != null &&
                GunTime.isWithin(lastUpdateTimestamp, (lastRefreshTick + 1L) * MILLIS_PER_TICK) &&
                ClientAimingProgress.getLocal() >= MIN_AIMING_PROGRESS
        }
        return showImpactPrediction
    }

    private fun updateResult(player: EntityPlayerSP, stack: ItemStack, config: Rangefinder) {
        impactPredictionColor = config.impactPredictionColor
        impactPredictionScale = config.impactPredictionScale
        clearResult()
        if (stack.item !is IGun || ClientAimingProgress.getLocal() < MIN_AIMING_PROGRESS) {
            return
        }
        val partialTicks = Minecraft.getMinecraft().renderPartialTicks
        val maxDistance = config.maxDistance.toDouble()
        val start = player.getPositionEyes(partialTicks)
        val look = player.getLook(partialTicks)
        val end = start.add(look.scale(maxDistance))
        val blockDistance = blockDistance(player.world, start, look, maxDistance)
        val entityDistance = entityDistance(player, start, end)?.takeIf { blockDistance == null || it <= blockDistance }
        val distance = entityDistance ?: blockDistance ?: return
        text = formatDistance(distance, config.maxDistance)
        if (entityDistance != null && entityDistance > 0.0 && config.isShowImpactPrediction) {
            updateImpactPrediction(stack, look, entityDistance)
        }
    }

    private fun blockDistance(world: World, start: Vec3d, look: Vec3d, maxDistance: Double): Double? {
        var from = 0.0
        while (from < maxDistance) {
            val to = min(from + BLOCK_TRACE_SEGMENT, maxDistance)
            BulletBlockRayTrace.rayTraceBlocks(world, start.add(look.scale(from)), start.add(look.scale(to)))
                ?.let { return start.distanceTo(it.hitVec) }
            from = to
        }
        return null
    }

    private fun entityDistance(player: EntityPlayer, start: Vec3d, end: Vec3d): Double? {
        val scanBox = AxisAlignedBB(start.x, start.y, start.z, end.x, end.y, end.z).grow(ENTITY_XZ_EXPAND, ENTITY_Y_EXPAND, ENTITY_XZ_EXPAND)
        return player.world.getEntitiesInAABBexcluding(player, scanBox) { entity ->
            entity != null && entity.canBeCollidedWith() && entity.isEntityAlive &&
                !(entity is EntityPlayer && entity.isSpectator) && !entity.isRidingSameEntity(player)
        }.mapNotNull { entity ->
            val box = entity.entityBoundingBox.grow(ENTITY_XZ_EXPAND, ENTITY_Y_EXPAND, ENTITY_XZ_EXPAND)
            // 1.12 从盒子内部出发时会返回穿出点，上游的 clip 此时没有结果
            if (box.contains(start)) null else box.calculateIntercept(start, end)?.hitVec?.let(start::distanceTo)
        }.minOrNull()
    }

    private fun updateImpactPrediction(stack: ItemStack, look: Vec3d, distance: Double) {
        val iGun = stack.item as? IGun ?: return
        val bullet = GunDataAccessor.getGunData(iGun.getGunId(stack))?.bulletData ?: return
        val baseSpeed = GunPropertyCache.of(stack)?.ammoSpeed ?: bullet.speed
        val speed = baseSpeed * LegacyConfigManager.common.globalBulletSpeedModifier.toFloat()
        val fov = FirstPersonFovHooks.getLastWorldFov() ?: Minecraft.getMinecraft().gameSettings.fovSetting
        if (speed <= 0f || fov <= 0f) {
            return
        }
        val drop = calculateDrop(distance, look.y, speed / 20f, bullet.gravity, bullet.friction)
        val projection = projectDrop(drop, distance, fov)
        if (projection.isFinite()) {
            impactProjectionY = projection
            showImpactPrediction = true
        }
    }

    private fun clearResult() {
        text = MISS_TEXT
        impactProjectionY = 0f
        showImpactPrediction = false
    }

    /** 四舍五入到米，并按测距上限的位数补零 */
    internal fun formatDistance(distance: Double, maxDistance: Float): String {
        val digits = MathHelper.floor(maxDistance + 0.5).toString().length
        return MathHelper.floor(distance + 0.5).toString().padStart(digits, '0')
    }

    /** 子弹飞到 distance 处时相对瞄准线的竖直偏移（负数为下坠），逐 tick 模拟重力与阻力 */
    internal fun calculateDrop(distance: Double, lookY: Double, speedPerTick: Float, gravity: Float, friction: Float): Double {
        var traveled = 0.0
        var vertical = 0.0
        var speed = speedPerTick.toDouble()
        var verticalVelocity = lookY * speedPerTick
        var ticks = 0
        while (ticks++ < 20 * 30 && traveled < distance && speed > 1.0e-4) {
            val step = min(speed, distance - traveled)
            vertical += verticalVelocity * (step / speed)
            traveled += step
            speed *= 1.0 - friction
            verticalVelocity = verticalVelocity * (1.0 - friction) - gravity
        }
        return vertical - lookY * distance
    }

    internal fun projectDrop(drop: Double, distance: Double, fovDegrees: Float): Float {
        val angle = atan2(-drop, max(distance, 0.001))
        return (tan(angle) / tan(Math.toRadians(fovDegrees.toDouble()) / 2.0)).toFloat()
    }

    /** 弹着点方框在定位组平面上需要的竖直偏移 */
    @JvmStatic
    fun calibratedYOffset(pose: Matrix4f, projection: Matrix4f): Float = calibratedYOffset(pose, projection, impactProjectionY)

    /**
     * 算出定位组平面上的 1 个单位在屏幕上对应多少，再换算成移动到 [projectionY] 需要的单位数。
     * 屏幕坐标以屏幕中心为 0、下边缘为 1。
     */
    internal fun calibratedYOffset(pose: Matrix4f, projection: Matrix4f, projectionY: Float): Float {
        val originY = projectY(pose, projection, 0f)
        val perUnit = projectY(pose, projection, 1f) - originY
        if (!perUnit.isFinite() || abs(perUnit) < 1.0e-6f) {
            return projectionY * FALLBACK_HALF_HEIGHT
        }
        return ((projectionY - originY) / perUnit).coerceIn(-1000f, 1000f)
    }

    private fun projectY(pose: Matrix4f, projection: Matrix4f, localY: Float): Float {
        val point = projection.transform(pose.transform(Vector4f(0f, localY, 0f, 1f)))
        return if (point.w() <= 0f) Float.NaN else -point.y() / point.w()
    }
}
