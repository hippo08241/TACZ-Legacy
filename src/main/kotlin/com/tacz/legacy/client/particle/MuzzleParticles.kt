package com.tacz.legacy.client.particle

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.client.event.FirstPersonFovHooks
import com.tacz.legacy.client.particle.snowstorm.SnowstormEmitter
import com.tacz.legacy.client.particle.snowstorm.SnowstormParticle
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.pojo.display.gun.MuzzleFlash
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.client.Minecraft
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.joml.Matrix4f
import java.util.WeakHashMap
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.tan

/** 一次开火的枪口粒子参数（上游 MuzzleParticleManager.MuzzleShot，第一/第三人称共用） */
internal class MuzzleShot(
    val flashId: ResourceLocation?,
    val flashScale: Float,
    val flashLightLevel: Int,
    val smokeId: ResourceLocation?,
    val smokeScale: Float,
    val offsetBb: Float,
    val thirdPersonFlashId: ResourceLocation?,
    val thirdPersonSmokeId: ResourceLocation?,
    val speedScale: Float,
    val smokeParticleCount: Float,
    val smokeSize: Float,
    val smokeDirection: SmokeDirection?,
)

/** 枪烟方向：已抵消渲染空间翻转的单位向量（+X 右、+Y 上、-Z 前） */
internal class SmokeDirection(val dirs: Array<FloatArray>, val spread: Float, val angleMode: Boolean)

/**
 * 第一人称枪口粒子（上游 MuzzleParticleManager）：开枪入队，第一人称渲染时绑定到 muzzle_flash 骨骼并立即发射；
 * 火光留在手部空间渲染，枪烟（to_world）投递到世界粒子。
 */
internal object MuzzleParticleManager {
    private const val FLASH_LIGHT_TIME_MS = 50L
    private const val BUILTIN_SMOKE_PARTICLE_COUNT = 15.0f
    private const val BUILTIN_SMOKE_SIZE = 1.0f

    private class PendingShoot(val shot: MuzzleShot)

    private class BoundEmitter(val emitter: SnowstormEmitter, val offsetBb: Float)

    private val pending = ArrayList<PendingShoot>()
    private val bound = ArrayList<BoundEmitter>()
    private var lightDisplayId: ResourceLocation? = null
    private var lightShootTime = -1L
    private var flashLightLevel = 0

    // ---------- 解析 ----------

    @JvmStatic
    fun resolveShot(gunItem: ItemStack): MuzzleShot? {
        val iGun = IGun.getIGunOrNull(gunItem) ?: return null
        val gunId = iGun.getGunId(gunItem)
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val displayId = TACZGunPackPresentation.resolveGunDisplayId(snapshot, gunId) ?: return null
        val muzzleFlash = TACZClientAssetManager.getGunDisplay(displayId)?.muzzleFlash ?: return null
        if (!muzzleFlash.isRenew) return null
        val effect = resolveAttachmentEffect(gunItem, iGun, gunId)
        val gunScale = muzzleFlash.scale
        // 未配置 flash_hider 的消音器：隐藏枪焰，保留枪烟
        var flashScale = gunScale * effect.flashScale
        if (effect.silenced && !effect.hasFlashHider) flashScale = 0f
        val lightLevel = ceil(muzzleFlash.flashLightLevel * effect.flashScale).toInt().coerceIn(0, 15)
        val smokeSize = applyAttachmentScale(muzzleFlash.smokeScale, BUILTIN_SMOKE_SIZE, effect.smokeScale)
        return MuzzleShot(
            flashId = muzzleFlash.firstPersonFlashId,
            flashScale = flashScale,
            flashLightLevel = lightLevel,
            smokeId = muzzleFlash.firstPersonSmokeId,
            smokeScale = gunScale * effect.smokeScale,
            offsetBb = effect.offsetBb,
            thirdPersonFlashId = muzzleFlash.thirdPersonFlashId,
            thirdPersonSmokeId = muzzleFlash.thirdPersonSmokeId,
            speedScale = muzzleFlash.initialSpeedScale * effect.smokeSpeedScale,
            smokeParticleCount = applyAttachmentScale(muzzleFlash.smokeParticleCount, BUILTIN_SMOKE_PARTICLE_COUNT, effect.smokeCountScale),
            smokeSize = smokeSize,
            smokeDirection = resolveSmokeDirection(muzzleFlash, effect),
        )
    }

    /** 枪械给 0（未配置）时用内置默认值作基数，否则配件倍率会被吞掉；倍率为 1 时原样透传 */
    internal fun applyAttachmentScale(gunValue: Float, builtinDefault: Float, scale: Float): Float {
        if (scale == 1.0f) return gunValue
        return (if (gunValue > 0f) gunValue else builtinDefault) * scale
    }

    private fun resolveSmokeDirection(muzzleFlash: MuzzleFlash, effect: MuzzleAttachmentEffect): SmokeDirection? {
        val config = effect.smokeDirectionConfig ?: muzzleFlash.smokeDirectionConfig ?: return null
        // 渲染空间绕 Z 翻转了 180°（+X 左、+Y 下），抵消后配置空间回到 +X 右、+Y 上
        val fixed = config.directions().map { floatArrayOf(-it[0], -it[1], it[2]) }.toTypedArray()
        return SmokeDirection(fixed, config.spread(), config.angleMode())
    }

    internal class MuzzleAttachmentEffect(
        val offsetBb: Float,
        val flashScale: Float,
        val smokeScale: Float,
        val smokeSpeedScale: Float,
        val smokeCountScale: Float,
        val smokeDirectionConfig: SmokeDirectionData.Config?,
        val silenced: Boolean,
        val hasFlashHider: Boolean,
    ) {
        companion object {
            val NONE = MuzzleAttachmentEffect(0f, 1f, 1f, 1f, 1f, null, silenced = false, hasFlashHider = false)
        }
    }

    private fun resolveAttachmentEffect(gunItem: ItemStack, iGun: IGun, gunId: ResourceLocation): MuzzleAttachmentEffect {
        var attachment = iGun.getAttachment(gunItem, AttachmentType.MUZZLE)
        if (attachment.isEmpty) attachment = iGun.getBuiltinAttachment(gunItem, AttachmentType.MUZZLE)
        val iAttachment = IAttachment.getIAttachmentOrNull(attachment) ?: return MuzzleAttachmentEffect.NONE
        val attachmentId = iAttachment.getAttachmentId(attachment)
        val offsetBb = TACZClientAssetManager.getAttachmentIndex(attachmentId)?.muzzleFlashOffset ?: 0f
        val data = TACZGunPackRuntimeRegistry.getSnapshot().attachmentDataFor(gunId, attachmentId)
        return attachmentEffectFromRaw(offsetBb, data?.raw, data?.modifiers?.get("silence")?.getValue() as? JsonElement)
    }

    internal fun attachmentEffectFromRaw(offsetBb: Float, raw: JsonObject?, silence: JsonElement?): MuzzleAttachmentEffect {
        if (raw == null) return MuzzleAttachmentEffect(offsetBb, 1f, 1f, 1f, 1f, null, silenced = false, hasFlashHider = false)
        fun scale(key: String): Float? = raw.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asFloat
            ?.takeIf { it.isFinite() && it >= 0f }
        val flashHider = scale("flash_hider")
        val directions = SmokeDirectionData.parse(
            raw.get("smoke_directions"),
            raw.get("smoke_spread_angle")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asFloat,
            raw.get("smoke_direction"),
            raw.get("smoke_spread")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asFloat,
        )
        val silenced = silence?.takeIf { it.isJsonObject }?.asJsonObject?.get("use_silence_sound")
            ?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrDefault(false) } ?: false
        return MuzzleAttachmentEffect(
            offsetBb = offsetBb,
            flashScale = flashHider ?: 1f,
            smokeScale = scale("smoke_hider") ?: 1f,
            smokeSpeedScale = scale("smoke_speed_scale") ?: 1f,
            smokeCountScale = scale("smoke_count_scale") ?: 1f,
            smokeDirectionConfig = directions,
            silenced = silenced,
            hasFlashHider = flashHider != null,
        )
    }

    // ---------- 开火 ----------

    /** 本机玩家开火（仅第一人称视角入队，否则切回第一人称时会一次性全发） */
    @JvmStatic
    fun onShoot(gunItem: ItemStack) {
        if (Minecraft.getMinecraft().gameSettings.thirdPersonView != 0) return
        val shot = resolveShot(gunItem)
        if (shot == null) {
            resetMuzzleLight()
            return
        }
        val iGun = IGun.getIGunOrNull(gunItem)
        lightDisplayId = iGun?.let { TACZGunPackPresentation.resolveGunDisplayId(TACZGunPackRuntimeRegistry.getSnapshot(), it.getGunId(gunItem)) }
        lightShootTime = GunTime.nowMillis()
        flashLightLevel = if (shot.flashId != null && shot.flashScale > 0f) shot.flashLightLevel else 0
        pending += PendingShoot(shot)
    }

    fun resetMuzzleLight() {
        lightDisplayId = null
        lightShootTime = -1L
        flashLightLevel = 0
    }

    /**
     * 上游 getFirstPersonModelLight：开火 50ms 内把第一人称枪的方块光提高到 flash_light_level（暗处最多 +10、上限 12），
     * 保留更亮的环境光与天空光。参数与返回值均为 0..15 的方块光。
     */
    @JvmStatic
    fun firstPersonBlockLight(displayId: ResourceLocation?, environmentBlockLight: Int): Int {
        if (lightDisplayId == null || flashLightLevel <= 0 || !GunTime.isWithin(lightShootTime, FLASH_LIGHT_TIME_MS) ||
            displayId != lightDisplayId
        ) {
            return environmentBlockLight
        }
        return boostedBlockLight(environmentBlockLight, flashLightLevel)
    }

    internal fun boostedBlockLight(environmentBlockLight: Int, flashLevel: Int): Int {
        if (environmentBlockLight >= 12) return environmentBlockLight
        val limit = minOf(12, environmentBlockLight + 10)
        return maxOf(environmentBlockLight, minOf(flashLevel, limit))
    }

    // ---------- 绑定 ----------

    /**
     * 第一人称渲染枪体后调用：消费开火请求，创建发射器并绑定到枪口骨骼。
     * @param basePose 第一人称基准矩阵（渲染枪体前的模型视图矩阵）
     * @param muzzleBone 枪口骨骼在手部视图空间中的矩阵；为 null 表示该枪没有枪口定位骨骼
     */
    fun spawnAndBind(basePose: Matrix4f, muzzleBone: Matrix4f?) {
        FirstPersonParticleSystem.markBound()
        if (muzzleBone == null) {
            pending.clear()
            return
        }
        val newEmitters = ArrayList<SnowstormEmitter>()
        if (pending.isNotEmpty()) {
            for (request in pending) {
                val shot = request.shot
                if (shot.flashId != null && shot.flashScale > 0f) {
                    createEmitter(shot.flashId, shot.offsetBb, newEmitters) { emitter ->
                        emitter.setVariable("muzzle_scale", shot.flashScale)
                        emitter.setVariable("muzzle_speed", shot.speedScale)
                    }
                }
                if (LegacyConfigManager.client.renderMuzzleSmoke && shot.smokeId != null && shot.smokeScale > 0f) {
                    createEmitter(shot.smokeId, shot.offsetBb, newEmitters) { emitter ->
                        writeSmokeVariables(emitter, shot)
                    }
                }
            }
            pending.clear()
        }
        val basePoseInv = Matrix4f(basePose).invert()
        val cameraRotationInv = FirstPersonParticleSystem.cameraRotationInverse()
        val worldScale = worldParticleScale()
        val iterator = bound.iterator()
        while (iterator.hasNext()) {
            val be = iterator.next()
            if (be.emitter.isFinished) {
                iterator.remove()
                continue
            }
            val muzzleView = Matrix4f(muzzleBone)
            // 沿枪口方向前移（Blockbench 单位 / 16 = 格）
            if (be.offsetBb != 0f) muzzleView.translate(0f, 0f, -be.offsetBb / 16f)
            be.emitter.worldParticleScale = worldScale
            be.emitter.setEmitterTransform(Matrix4f(basePoseInv).mul(muzzleView), Matrix4f(cameraRotationInv).mul(toWorldMuzzleView(muzzleView)))
        }
        // 新发射器立即 tick(0)：本帧即可见
        for (emitter in newEmitters) emitter.tick(0f)
        if (newEmitters.isNotEmpty() && FOCUSED_SMOKE) {
            TACZLegacy.logger.info(
                "[FocusedSmoke] MUZZLE_PARTICLES_SPAWNED emitters={} local={} world={} defs={}",
                newEmitters.size,
                newEmitters.sumOf { it.particles.size },
                WorldParticleManager.particles.size,
                newEmitters.joinToString(",") { it.definition.identifier.toString() },
            )
        }
    }

    private val FOCUSED_SMOKE: Boolean = java.lang.Boolean.getBoolean("tacz.focusedSmoke")

    /** 测试截图用：放慢粒子时间（默认 1） */
    internal val DEBUG_TIME_SCALE: Float =
        System.getProperty("tacz.focusedSmoke.particleTimeScale")?.toFloatOrNull()?.takeIf { it > 0f } ?: 1f

    private inline fun createEmitter(
        id: ResourceLocation,
        offsetBb: Float,
        newEmitters: MutableList<SnowstormEmitter>,
        configure: (SnowstormEmitter) -> Unit,
    ) {
        val definition = TACZClientAssetManager.getParticleDefinition(id)
        if (definition == null) {
            TACZLegacy.logger.warn("Muzzle particle definition {} not found, skipped", id)
            return
        }
        val emitter = FirstPersonParticleSystem.addEmitter(definition)
        configure(emitter)
        bound += BoundEmitter(emitter, offsetBb)
        newEmitters += emitter
    }

    internal fun writeSmokeVariables(emitter: SnowstormEmitter, shot: MuzzleShot) {
        emitter.setVariable("smoke_size", shot.smokeSize)
        emitter.setVariable("smoke_vel", shot.speedScale)
        emitter.setVariable("smoke_count", shot.smokeParticleCount)
        writeSmokeDirectionVariables(emitter, shot.smokeDirection)
    }

    /** 上游 writeSmokeDirectionVariables：方向平铺成 4 组标量，未用槽位写 0 */
    internal fun writeSmokeDirectionVariables(emitter: SnowstormEmitter, direction: SmokeDirection?) {
        val count = direction?.dirs?.size ?: 0
        emitter.setVariable("smoke_dir_n", count.toFloat())
        emitter.setVariable("smoke_spread", direction?.spread ?: 0f)
        emitter.setVariable("smoke_angle_mode", if (direction != null && direction.angleMode) 1f else 0f)
        for (i in 0 until SmokeDirectionData.MAX_DIRECTIONS) {
            var x = 0f; var y = 0f; var z = 0f
            var ux = 0f; var uy = 0f; val uz = 0f
            var vx = 0f; var vy = 0f; var vz = 0f
            if (direction != null && i < count) {
                val dir = direction.dirs[i]
                x = dir[0]; y = dir[1]; z = dir[2]
                val lateral = hypot(x, y)
                if (lateral > 1.0e-6f) {
                    ux = -y / lateral
                    uy = x / lateral
                } else {
                    ux = 1f
                }
                vx = y * uz - z * uy
                vy = z * ux - x * uz
                vz = x * uy - y * ux
            }
            emitter.setVariable("smoke_dir${i}_x", x)
            emitter.setVariable("smoke_dir${i}_y", y)
            emitter.setVariable("smoke_dir${i}_z", z)
            emitter.setVariable("smoke_u${i}_x", ux)
            emitter.setVariable("smoke_u${i}_y", uy)
            emitter.setVariable("smoke_u${i}_z", uz)
            emitter.setVariable("smoke_v${i}_x", vx)
            emitter.setVariable("smoke_v${i}_y", vy)
            emitter.setVariable("smoke_v${i}_z", vz)
        }
    }

    /** tan(handFov/2) / tan(worldFov/2) */
    internal fun handToWorldTanRatio(): Float {
        val handFov = FirstPersonFovHooks.getLastItemModelFov() ?: return 1f
        val worldFov = FirstPersonFovHooks.getLastWorldFov() ?: return 1f
        return handToWorldTanRatio(handFov, worldFov)
    }

    internal fun handToWorldTanRatio(handFov: Float, worldFov: Float): Float {
        if (handFov <= 0f || worldFov <= 0f) return 1f
        val handTan = tan(Math.toRadians(handFov.toDouble()) / 2.0)
        val worldTan = tan(Math.toRadians(worldFov.toDouble()) / 2.0)
        if (kotlin.math.abs(worldTan) < 1.0e-6) return 1f
        return (handTan / worldTan).toFloat()
    }

    /** 世界粒子在屏幕上保持手部 FOV 观感的尺寸倍率 */
    internal fun worldParticleScale(): Float {
        val ratio = handToWorldTanRatio()
        return if (ratio > 1.0e-4f && ratio.isFinite()) 1f / ratio else 1f
    }

    /** 上游 toWorldMuzzleView：横向 (x, y) 乘 tan(world/2)/tan(model/2)，深度保持真实 */
    private fun toWorldMuzzleView(muzzleView: Matrix4f): Matrix4f {
        val ratio = handToWorldTanRatio()
        if (ratio <= 1.0e-4f || kotlin.math.abs(ratio - 1f) <= 1.0e-4f) return Matrix4f(muzzleView)
        val lateral = 1f / ratio
        return Matrix4f().scaling(lateral, lateral, 1f).mul(muzzleView)
    }

    fun clear() {
        pending.clear()
        bound.clear()
        resetMuzzleLight()
    }
}

/**
 * 第三人称枪口粒子（上游 ThirdPersonMuzzleParticleManager）：任何射手开火后，在其第三人称持枪渲染时
 * 于枪口世界位置生成火光（跟随枪口 150ms）和一次性枪烟。
 */
internal object ThirdPersonMuzzleParticleManager {
    private const val FLASH_WINDOW_MS = 150L
    private val pendingSmoke = WeakHashMap<EntityLivingBase, MuzzleShot>()
    private val flashParams = WeakHashMap<EntityLivingBase, MuzzleShot>()
    private val flashEmitters = WeakHashMap<EntityLivingBase, SnowstormEmitter>()
    private val flashStart = WeakHashMap<EntityLivingBase, Long>()

    @JvmStatic
    fun onShoot(shooter: EntityLivingBase, gunItem: ItemStack) {
        val mc = Minecraft.getMinecraft()
        if (shooter == mc.player && mc.gameSettings.thirdPersonView == 0) return
        val shot = MuzzleParticleManager.resolveShot(gunItem) ?: return
        pendingSmoke[shooter] = shot
        flashParams[shooter] = shot
        flashStart[shooter] = GunTime.nowMillis()
    }

    /** @param muzzleWorld 枪口在世界中的完整变换（平移为绝对世界坐标） */
    @JvmStatic
    fun onMuzzleRendered(entity: EntityLivingBase, muzzleWorld: Matrix4f) {
        val now = GunTime.nowMillis()
        val start = flashStart[entity]
        if (start != null) {
            if (now < start || now - start >= FLASH_WINDOW_MS) {
                flashStart.remove(entity)
                flashParams.remove(entity)
                flashEmitters.remove(entity)
            } else {
                val existing = flashEmitters[entity]
                if (existing == null) {
                    val shot = flashParams[entity]
                    val id = shot?.thirdPersonFlashId
                    if (shot != null && id != null && shot.flashScale > 0f) {
                        TACZClientAssetManager.getParticleDefinition(id)?.let { definition ->
                            val emitter = WorldParticleManager.addEmitter(definition, muzzleWorld)
                            emitter.setVariable("muzzle_scale", shot.flashScale)
                            emitter.setVariable("muzzle_speed", shot.speedScale)
                            emitter.followAnchor = true
                            flashEmitters[entity] = emitter
                            logFocusedSmoke("flash", entity, definition.identifier)
                        }
                    }
                } else if (!WorldParticleManager.updateAnchor(existing, muzzleWorld)) {
                    flashEmitters.remove(entity)
                }
            }
        }
        val shot = pendingSmoke.remove(entity) ?: return
        val smokeId = shot.thirdPersonSmokeId ?: return
        if (!LegacyConfigManager.client.renderMuzzleSmoke || shot.smokeScale <= 0f) return
        val definition = TACZClientAssetManager.getParticleDefinition(smokeId) ?: return
        val emitter = WorldParticleManager.addEmitter(definition, muzzleWorld)
        MuzzleParticleManager.writeSmokeVariables(emitter, shot)
        logFocusedSmoke("smoke", entity, definition.identifier)
    }

    private val FOCUSED_SMOKE: Boolean = java.lang.Boolean.getBoolean("tacz.focusedSmoke")

    private fun logFocusedSmoke(kind: String, entity: EntityLivingBase, id: ResourceLocation) {
        if (!FOCUSED_SMOKE) return
        TACZLegacy.logger.info("[FocusedSmoke] TP_MUZZLE_EMITTER kind={} entity={} def={} worldParticles={}", kind, entity.name, id, WorldParticleManager.particles.size)
    }

    fun clear() {
        pendingSmoke.clear()
        flashParams.clear()
        flashEmitters.clear()
        flashStart.clear()
    }
}

/** 第一人称局部粒子系统（上游 SBM FirstPersonParticleSystem）：逐帧更新，在手部渲染 pass 中绘制 */
internal object FirstPersonParticleSystem {
    private val emitters = ArrayList<SnowstormEmitter>()
    private var lastTickNanos = 0L
    private var boundThisFrame = false
    private var framesWithoutBinding = 0

    val activeEmitters: List<SnowstormEmitter> get() = emitters

    fun addEmitter(definition: com.tacz.legacy.client.particle.snowstorm.SnowstormDefinition): SnowstormEmitter {
        val emitter = SnowstormEmitter(definition)
        emitter.fovCompensatedWorldParticles = true
        emitter.enableFirstPersonMode()
        emitter.worldParticleSink = { particle -> WorldParticleManager.deliverFirstPerson(particle, emitter) }
        emitters += emitter
        return emitter
    }

    fun markBound() {
        boundThisFrame = true
    }

    /** 每帧开始时调用（渲染 tick START） */
    fun tick() {
        val now = GunTime.nowNanos()
        val dt = if (lastTickNanos == 0L) 0f else ((now - lastTickNanos) / 1.0e9f).coerceIn(0f, 0.1f) * MuzzleParticleManager.DEBUG_TIME_SCALE
        lastTickNanos = now
        // 第一人称枪没有渲染（切到第三人称、收枪等）时丢弃局部发射器，避免沿用过期的手部变换
        if (boundThisFrame) framesWithoutBinding = 0 else framesWithoutBinding++
        boundThisFrame = false
        if (framesWithoutBinding > 2 && emitters.isNotEmpty()) {
            emitters.forEach(SnowstormEmitter::discard)
            emitters.clear()
            MuzzleParticleManager.clear()
            return
        }
        val iterator = emitters.iterator()
        while (iterator.hasNext()) {
            val emitter = iterator.next()
            emitter.tick(dt)
            if (emitter.isFinished) iterator.remove()
        }
    }

    /** 世界对齐空间 → 视图空间 的相机旋转的逆（上游 cameraRotationInv） */
    fun cameraRotationInverse(): Matrix4f {
        val mc = Minecraft.getMinecraft()
        val entity = mc.renderViewEntity ?: return Matrix4f()
        val partial = mc.renderPartialTicks
        val pitch = entity.prevRotationPitch + (entity.rotationPitch - entity.prevRotationPitch) * partial
        val yaw = entity.prevRotationYaw + (entity.rotationYaw - entity.prevRotationYaw) * partial
        return Matrix4f()
            .rotationX(Math.toRadians(pitch.toDouble()).toFloat())
            .rotateY(Math.toRadians((yaw + 180f).toDouble()).toFloat())
            .invert()
    }

    fun clear() {
        emitters.clear()
        lastTickNanos = 0L
    }
}

/**
 * 世界空间粒子（上游投递到原版 ParticleEngine 的 SnowStormParticle）与世界发射器（上游 WorldEmitterManager）。
 * 按 20Hz 更新、渲染时插值；暂停时不更新。
 */
internal object WorldParticleManager {
    private const val MAX_WORLD_PARTICLES = 4096

    private class WorldEmitter(val emitter: SnowstormEmitter, var anchor: Matrix4f)

    val particles: MutableList<SnowstormParticle> = ArrayList()
    private val emitters = ArrayList<WorldEmitter>()

    /** 第一人称发射器投递：坐标在“以相机为原点的世界对齐空间”，加上相机世界位置 */
    fun deliverFirstPerson(particle: SnowstormParticle, emitter: SnowstormEmitter) {
        val camera = ParticleCamera.cameraWorldPosition() ?: return
        particle.worldX = particle.x + camera[0]
        particle.worldY = particle.y + camera[1]
        particle.worldZ = particle.z + camera[2]
        particle.birthFovScale = if (emitter.fovCompensatedWorldParticles) emitter.worldParticleScale else 0f
        add(particle)
    }

    private fun deliverWorld(particle: SnowstormParticle, emitter: SnowstormEmitter) {
        // 世界发射器的 worldTransform 平移已是绝对世界坐标
        particle.worldX = particle.x.toDouble()
        particle.worldY = particle.y.toDouble()
        particle.worldZ = particle.z.toDouble()
        if (emitter.followAnchor) {
            val local = org.joml.Vector4f(particle.x, particle.y, particle.z, 1f)
            Matrix4f(emitter.getWorldTransform()).invert().transform(local)
            particle.followLocal = floatArrayOf(local.x, local.y, local.z)
        }
        add(particle)
    }

    private fun add(particle: SnowstormParticle) {
        particle.prevX = particle.worldX
        particle.prevY = particle.worldY
        particle.prevZ = particle.worldZ
        particle.prevRotation = particle.rotation
        particle.x = 0f; particle.y = 0f; particle.z = 0f
        if (particles.size >= MAX_WORLD_PARTICLES) particles.removeAt(0)
        particles += particle
    }

    fun addEmitter(definition: com.tacz.legacy.client.particle.snowstorm.SnowstormDefinition, anchor: Matrix4f): SnowstormEmitter {
        val emitter = SnowstormEmitter(definition)
        emitter.setEmitterTransform(Matrix4f(), anchor)
        emitter.worldParticleSink = { particle -> deliverWorld(particle, emitter) }
        emitters += WorldEmitter(emitter, Matrix4f(anchor))
        return emitter
    }

    fun updateAnchor(emitter: SnowstormEmitter, anchor: Matrix4f): Boolean {
        val entry = emitters.firstOrNull { it.emitter === emitter }
        if (entry == null) {
            // 发射器结束后其粒子仍可能在跟随锚点
            if (particles.any { it.emitter === emitter }) {
                emitter.setEmitterTransform(Matrix4f(), anchor)
                return true
            }
            return false
        }
        entry.anchor.set(anchor)
        emitter.setEmitterTransform(Matrix4f(), anchor)
        return true
    }

    /** 客户端 tick（20Hz） */
    fun tick() {
        val dt = 1f / 20f * MuzzleParticleManager.DEBUG_TIME_SCALE
        val emitterIterator = emitters.iterator()
        while (emitterIterator.hasNext()) {
            val entry = emitterIterator.next()
            entry.emitter.tick(dt)
            if (entry.emitter.isFinished) emitterIterator.remove()
        }
        val iterator = particles.iterator()
        while (iterator.hasNext()) {
            val p = iterator.next()
            p.prevX = p.worldX
            p.prevY = p.worldY
            p.prevZ = p.worldZ
            p.prevRotation = p.rotation
            p.emitter.updateParticle(p, dt)
            p.worldX += p.x
            p.worldY += p.y
            p.worldZ += p.z
            p.x = 0f; p.y = 0f; p.z = 0f
            if (!p.alive) iterator.remove()
        }
    }

    fun clear() {
        particles.clear()
        emitters.clear()
    }
}

/** 上游 MuzzleFlashRender 的消音器判断：枪口配件的 silence 修改器里 use_silence_sound 为 true */
internal object MuzzleSilenceCheck {
    @JvmStatic
    fun isSilenced(gunItem: ItemStack, iGun: IGun): Boolean {
        var attachment = iGun.getAttachment(gunItem, AttachmentType.MUZZLE)
        if (attachment.isEmpty) attachment = iGun.getBuiltinAttachment(gunItem, AttachmentType.MUZZLE)
        val iAttachment = IAttachment.getIAttachmentOrNull(attachment) ?: return false
        val data = TACZGunPackRuntimeRegistry.getSnapshot().attachmentDataFor(iGun.getGunId(gunItem), iAttachment.getAttachmentId(attachment))
        val silence = data?.modifiers?.get("silence")?.getValue() as? JsonElement ?: return false
        return MuzzleParticleManager.attachmentEffectFromRaw(0f, data.raw, silence).silenced
    }
}

