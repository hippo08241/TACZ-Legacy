package com.tacz.legacy.client.particle.snowstorm

import com.tacz.legacy.client.particle.molang.MolangExpression
import com.tacz.legacy.client.particle.molang.MolangScope
import org.joml.Matrix4f
import org.joml.Vector4f
import java.util.Random
import kotlin.math.acos
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** 单个粒子（与上游 SBM ParticleInstance 对应）。坐标所在空间见 [worldSpace]/[fpDetached]。 */
public class SnowstormParticle internal constructor(public val emitter: SnowstormEmitter) {
    public var x: Float = 0f
    public var y: Float = 0f
    public var z: Float = 0f
    public var vx: Float = 0f
    public var vy: Float = 0f
    public var vz: Float = 0f
    public var r: Float = 1f
    public var g: Float = 1f
    public var b: Float = 1f
    public var a: Float = 1f
    public var width: Float = 0.1f
    public var height: Float = 0.1f
    /** 自旋（度） */
    public var rotation: Float = 0f
    public var rotationRate: Float = 0f
    public var age: Float = 0f
    public var maxLifetime: Float = 1f
    public var random1: Float = 0f
    public var random2: Float = 0f
    public var random3: Float = 0f
    public var random4: Float = 0f
    public var u0: Float = 0f
    public var v0: Float = 0f
    public var u1: Float = 1f
    public var v1: Float = 1f
    /** 出生时定位器的缩放快照 */
    public var spawnScale: Float = 1f
    public var alive: Boolean = true
    /** 已投递到世界（坐标为世界坐标，由世界粒子管理器驱动） */
    public var worldSpace: Boolean = false
    /** 第一人称脱离定位器（坐标在第一人称基准空间） */
    public var fpDetached: Boolean = false

    // 世界粒子插值与渲染用
    public var prevX: Double = 0.0
    public var prevY: Double = 0.0
    public var prevZ: Double = 0.0
    public var worldX: Double = 0.0
    public var worldY: Double = 0.0
    public var worldZ: Double = 0.0
    public var prevRotation: Float = 0f
    /** 出生时的世界粒子 FOV 补偿倍率（≤0 表示不补偿） */
    public var birthFovScale: Float = 0f
    /** 锚点跟随：出生时相对锚点的局部坐标 */
    public var followLocal: FloatArray? = null

    internal fun tick(dt: Float) {
        x += vx * dt
        y += vy * dt
        z += vz * dt
        rotation += rotationRate * dt
        age += dt
        if (age >= maxLifetime) alive = false
    }
}

/**
 * 粒子发射器（上游 SBM ParticleEmitterInstance 的精简移植）。
 * 每个发射器有自己的 Molang 变量表，[setVariable] 写入的 `v.xxx` 只对本发射器的粒子生效。
 */
public class SnowstormEmitter(
    public val definition: SnowstormDefinition,
    private val random: Random = Random(),
) {
    public val scope: MolangScope = MolangScope(random)
    private val variableOverrides = LinkedHashMap<String, Double>()
    public val particles: MutableList<SnowstormParticle> = ArrayList()

    public var emitterAge: Float = 0f
        private set
    public var emitterLifetime: Float = 0f
        private set
    public var active: Boolean = true
        private set
    public var removed: Boolean = false
        private set
    private var sleeping = false
    private var sleepTimer = 0f
    private var instantEmitted = false
    private var steadyAccumulator = 0f
    private var created = false
    private val emitterRandom = FloatArray(4) { random.nextFloat() }
    /** 发射器的变量已经写入 [scope]，不需要为每个粒子重写 */
    private var emitterBound = false

    // 局部空间与变换
    private val emitterTransform = Matrix4f()
    private val worldTransform = Matrix4f()
    private var hasTransform = false
    public val localPosition: Boolean = definition.emitter.localSpace?.position ?: false
    public val localRotation: Boolean = localPosition && (definition.emitter.localSpace?.rotation ?: false)
    public val localVelocity: Boolean = definition.emitter.localSpace?.velocity ?: false
    private var fpMode = false
    private var fpLocalPosition = false
    private var fpLocalRotation = false
    private var fpToWorld = false

    /** 投递到世界的粒子尺寸附加倍率（第一人称手部/世界 FOV 补偿） */
    public var worldParticleScale: Float = 1f
    public var fovCompensatedWorldParticles: Boolean = false
    /** 世界粒子渲染时跟随 [worldTransform]（第三人称枪口火光） */
    public var followAnchor: Boolean = false

    /** 世界空间粒子的出生回调；为 null 时留在 [particles] 里 */
    public var worldParticleSink: ((SnowstormParticle) -> Unit)? = null

    public val isFinished: Boolean get() = removed && particles.isEmpty()

    /** 第一人称模式：按 `sbm:fp_emitter_local_space` 配置 */
    public fun enableFirstPersonMode() {
        val fp = definition.emitter.fpLocalSpace ?: return
        fpMode = true
        fpLocalPosition = fp.position
        fpLocalRotation = fp.position && fp.rotation
        fpToWorld = fp.toWorld
    }

    public fun setVariable(name: String, value: Float) {
        variableOverrides["v." + name.lowercase()] = value.toDouble()
        emitterBound = false
    }

    public fun setEmitterTransform(locator: Matrix4f, world: Matrix4f) {
        emitterTransform.set(locator)
        worldTransform.set(world)
        hasTransform = true
    }

    public fun getWorldTransform(): Matrix4f = worldTransform

    public fun getEmitterTransform(): Matrix4f = emitterTransform

    public fun discard() {
        removed = true
        active = false
        sleeping = false
        particles.clear()
    }

    public fun tick(dt: Float) {
        if (!created) {
            created = true
            restartCycle()
        }
        if (removed) {
            updateParticles(dt)
            return
        }
        if (sleeping) {
            sleepTimer -= dt
            if (sleepTimer <= 0f) restartCycle()
            updateParticles(dt)
            return
        }
        bindEmitter()
        definition.emitter.perUpdateExpression?.evaluate(scope)
        updateLifetime(dt)
        updateRate(dt)
        updateParticles(dt)
    }

    private fun restartCycle() {
        removed = false
        sleeping = false
        active = true
        emitterAge = 0f
        instantEmitted = false
        steadyAccumulator = 0f
        bindEmitter()
        emitterLifetime = when (val lifetime = definition.emitter.lifetime) {
            is SnowstormDefinition.Lifetime.Once -> lifetime.activeTime.eval()
            is SnowstormDefinition.Lifetime.Looping -> lifetime.activeTime.eval()
            is SnowstormDefinition.Lifetime.Expression -> 0f
        }
        bindEmitter()
        definition.emitter.creationExpression?.evaluate(scope)
    }

    private fun updateLifetime(dt: Float) {
        when (val lifetime = definition.emitter.lifetime) {
            is SnowstormDefinition.Lifetime.Once -> {
                emitterAge += dt
                bindEmitter()
                if (emitterAge >= lifetime.activeTime.eval()) {
                    removed = true
                    active = false
                }
            }
            is SnowstormDefinition.Lifetime.Looping -> {
                emitterAge += dt
                bindEmitter()
                if (emitterAge >= lifetime.activeTime.eval()) {
                    active = false
                    val sleep = lifetime.sleepTime.eval()
                    if (sleep <= 0f) {
                        restartCycle()
                    } else {
                        sleeping = true
                        sleepTimer = sleep
                    }
                }
            }
            is SnowstormDefinition.Lifetime.Expression -> {
                emitterAge += dt
                bindEmitter()
                if (lifetime.expiration.eval() != 0f) {
                    removed = true
                    active = false
                } else {
                    active = lifetime.activation.eval() != 0f
                }
            }
        }
    }

    private fun updateRate(dt: Float) {
        if (!active) return
        when (val rate = definition.emitter.rate) {
            is SnowstormDefinition.Rate.Instant -> {
                if (instantEmitted) return
                val count = rate.count.eval().toInt()
                repeat(count.coerceIn(0, MAX_PARTICLES)) { spawnParticle() }
                instantEmitted = true
            }
            is SnowstormDefinition.Rate.Steady -> {
                val max = rate.maxParticles.eval().toInt()
                steadyAccumulator += rate.spawnRate.eval() * dt
                while (steadyAccumulator >= 1f && particles.size < max.coerceAtMost(MAX_PARTICLES)) {
                    steadyAccumulator -= 1f
                    spawnParticle()
                }
            }
            null -> Unit
        }
    }

    private fun bindEmitter() {
        scope.set("v.emitter_age", emitterAge.toDouble())
        scope.set("v.emitter_lifetime", emitterLifetime.toDouble())
        scope.set("v.emitter_random_1", emitterRandom[0].toDouble())
        scope.set("v.emitter_random_2", emitterRandom[1].toDouble())
        scope.set("v.emitter_random_3", emitterRandom[2].toDouble())
        scope.set("v.emitter_random_4", emitterRandom[3].toDouble())
        for ((name, value) in variableOverrides) scope.set(name, value)
        emitterBound = true
        scope.assigned = false
    }

    private fun bindParticle(p: SnowstormParticle) {
        scope.set("v.particle_age", p.age.toDouble())
        scope.set("v.particle_lifetime", p.maxLifetime.toDouble())
        scope.set("v.particle_random_1", p.random1.toDouble())
        scope.set("v.particle_random_2", p.random2.toDouble())
        scope.set("v.particle_random_3", p.random3.toDouble())
        scope.set("v.particle_random_4", p.random4.toDouble())
    }

    private fun MolangExpression.eval(): Float = evaluate(scope).toFloat()

    private fun spawnParticle() {
        val p = SnowstormParticle(this)
        p.random1 = random.nextFloat()
        p.random2 = random.nextFloat()
        p.random3 = random.nextFloat()
        p.random4 = random.nextFloat()
        p.age = 0f
        p.maxLifetime = 1f
        bindParticle(p)
        val shape = definition.emitter.shape
        shape?.let { applyShapePosition(it, p) }
        val config = definition.particle
        // 上游组件顺序：初速度(-500) → 自旋(-490) → 寿命(100) → 外观(200) → 着色(210)
        config.initialVelocity?.let {
            p.vx = it[0].eval()
            p.vy = it[1].eval()
            p.vz = it[2].eval()
        }
        config.initialSpeed?.let { speedExpr ->
            val speed = speedExpr.eval()
            if (speed != 0f && shape != null) applyShapeDirection(shape, p, speed)
        }
        config.initialRotation?.let { p.rotation = it.eval() }
        config.initialRotationRate?.let { p.rotationRate = it.eval() }
        p.maxLifetime = config.maxLifetime.eval()
        bindParticle(p)
        applyAppearance(p)
        applyTint(p)
        if (hasTransform) applyLocalSpaceOnSpawn(p)
        val sink = worldParticleSink
        if (sink != null && p.worldSpace) {
            sink(p)
        } else {
            particles += p
        }
    }

    private fun applyShapePosition(shape: SnowstormDefinition.Shape, p: SnowstormParticle) {
        val ox = shape.offset[0].eval()
        val oy = shape.offset[1].eval()
        val oz = shape.offset[2].eval()
        when (shape.kind) {
            SnowstormDefinition.ShapeKind.POINT -> {
                p.x = ox; p.y = oy; p.z = oz
            }
            SnowstormDefinition.ShapeKind.SPHERE -> {
                val radius = shape.radius.eval()
                val theta = random.nextFloat() * Math.PI.toFloat() * 2f
                val phi = acos(2f * random.nextFloat() - 1f)
                val dist = if (shape.surfaceOnly) radius else radius * cbrt(random.nextFloat())
                p.x = ox + dist * sin(phi) * cos(theta)
                p.y = oy + dist * cos(phi)
                p.z = oz + dist * sin(phi) * sin(theta)
            }
            SnowstormDefinition.ShapeKind.BOX -> {
                val hx = shape.halfDimensions[0].eval()
                val hy = shape.halfDimensions[1].eval()
                val hz = shape.halfDimensions[2].eval()
                var px = (random.nextFloat() * 2f - 1f) * hx
                var py = (random.nextFloat() * 2f - 1f) * hy
                var pz = (random.nextFloat() * 2f - 1f) * hz
                if (shape.surfaceOnly) {
                    when (random.nextInt(3)) {
                        0 -> px = if (random.nextBoolean()) hx else -hx
                        1 -> py = if (random.nextBoolean()) hy else -hy
                        else -> pz = if (random.nextBoolean()) hz else -hz
                    }
                }
                p.x = ox + px; p.y = oy + py; p.z = oz + pz
            }
            SnowstormDefinition.ShapeKind.DISC -> {
                val radius = shape.radius.eval()
                val angle = random.nextFloat() * Math.PI.toFloat() * 2f
                val dist = if (shape.surfaceOnly) radius else radius * sqrt(random.nextFloat())
                val normal = shape.planeNormal?.let { floatArrayOf(it[0].eval(), it[1].eval(), it[2].eval()) } ?: floatArrayOf(0f, 1f, 0f)
                val basis = discBasis(normal)
                val c = cos(angle) * dist
                val s = sin(angle) * dist
                p.x = ox + basis[0] * c + basis[3] * s
                p.y = oy + basis[1] * c + basis[4] * s
                p.z = oz + basis[2] * c + basis[5] * s
            }
        }
    }

    private fun applyShapeDirection(shape: SnowstormDefinition.Shape, p: SnowstormParticle, speed: Float) {
        var dx: Float
        var dy: Float
        var dz: Float
        val custom = shape.direction
        if (shape.directionMode == SnowstormDefinition.DirectionMode.CUSTOM && custom != null) {
            dx = custom[0].eval(); dy = custom[1].eval(); dz = custom[2].eval()
        } else {
            dx = p.x - shape.offset[0].eval()
            dy = p.y - shape.offset[1].eval()
            dz = p.z - shape.offset[2].eval()
        }
        if (shape.directionMode == SnowstormDefinition.DirectionMode.INWARDS) {
            dx = -dx; dy = -dy; dz = -dz
        }
        val length = sqrt(dx * dx + dy * dy + dz * dz)
        if (length > 0.0001f) {
            dx /= length; dy /= length; dz /= length
        } else {
            // 方向为零向量：均匀随机
            val theta = random.nextFloat() * Math.PI.toFloat() * 2f
            val phi = acos(2f * random.nextFloat() - 1f)
            dx = sin(phi) * cos(theta)
            dy = cos(phi)
            dz = sin(phi) * sin(theta)
        }
        p.vx = dx * speed
        p.vy = dy * speed
        p.vz = dz * speed
    }

    private fun applyAppearance(p: SnowstormParticle) {
        val billboard = definition.particle.billboard ?: return
        p.width = billboard.size[0].eval()
        p.height = billboard.size[1].eval()
        val flipbook = billboard.flipbook
        val texW = billboard.textureWidth.toFloat()
        val texH = billboard.textureHeight.toFloat()
        if (flipbook != null) {
            val maxFrame = flipbook.maxFrame.eval().toInt()
            val frame = if (flipbook.stretchToLifetime && p.maxLifetime > 0f) {
                (p.age / p.maxLifetime) * maxFrame
            } else {
                p.age * flipbook.framesPerSecond
            }
            val frameIndex = maxOf(0, if (flipbook.loop && maxFrame > 0) frame.toInt() % maxFrame else minOf(frame.toInt(), maxFrame - 1))
            val u = flipbook.baseUv[0].eval() + flipbook.stepUv[0].eval() * frameIndex
            val v = flipbook.baseUv[1].eval() + flipbook.stepUv[1].eval() * frameIndex
            p.u0 = u / texW
            p.v0 = v / texH
            p.u1 = (u + flipbook.sizeUv[0].eval()) / texW
            p.v1 = (v + flipbook.sizeUv[1].eval()) / texH
        } else {
            val uv = billboard.uv ?: return
            val u = uv[0].eval()
            val v = uv[1].eval()
            p.u0 = u / texW
            p.v0 = v / texH
            p.u1 = (u + uv[2].eval()) / texW
            p.v1 = (v + uv[3].eval()) / texH
        }
    }

    private fun applyTint(p: SnowstormParticle) {
        when (val tint = definition.particle.tinting) {
            is SnowstormDefinition.Tinting.Static -> {
                p.r = tint.color[0].eval(); p.g = tint.color[1].eval(); p.b = tint.color[2].eval(); p.a = tint.color[3].eval()
            }
            is SnowstormDefinition.Tinting.Gradient -> {
                val colors = tint.colors
                if (colors.size == 1) {
                    p.r = colors[0][0].eval(); p.g = colors[0][1].eval(); p.b = colors[0][2].eval(); p.a = colors[0][3].eval()
                    return
                }
                val stops = tint.stops
                val t = tint.interpolant.eval().coerceIn(stops[0], stops[stops.size - 1])
                var index = 0
                for (i in 0 until stops.size - 1) if (t >= stops[i]) index = i
                if (index >= colors.size - 1) index = colors.size - 2
                val start = stops[index]
                val end = stops[index + 1]
                val frac = (if (end > start) (t - start) / (end - start) else 0f).coerceIn(0f, 1f)
                val c0 = colors[index]
                val c1 = colors[index + 1]
                fun mix(i: Int): Float { val from = c0[i].eval(); return from + (c1[i].eval() - from) * frac }
                p.r = mix(0); p.g = mix(1); p.b = mix(2); p.a = mix(3)
            }
            null -> Unit
        }
    }

    /** 每次更新（第一人称每帧、世界粒子每 tick）：上游组件 update 顺序后再积分 */
    public fun updateParticle(p: SnowstormParticle, dt: Float) {
        if (!emitterBound || scope.assigned) {
            bindEmitter()
        }
        bindParticle(p)
        val config = definition.particle
        config.perUpdateExpression?.evaluate(scope)
        config.expirationExpression?.let { if (it.eval() != 0f) p.alive = false }
        if (config.billboard?.dynamic == true) applyAppearance(p)
        if (config.tinting != null) applyTint(p)
        config.motion?.let { motion ->
            // 上游 ParticleMotionDynamic 固定以 1/20 秒为步长
            val step = 1f / 20f
            motion.linearAcceleration?.let {
                p.vx += it[0].eval() * step
                p.vy += it[1].eval() * step
                p.vz += it[2].eval() * step
            }
            motion.linearDrag?.let {
                val factor = maxOf(0f, 1f - it.eval() * step)
                p.vx *= factor; p.vy *= factor; p.vz *= factor
            }
            motion.rotationAcceleration?.let { p.rotationRate += it.eval() * step }
            motion.rotationDrag?.let { p.rotationRate *= maxOf(0f, 1f - it.eval() * step) }
        }
        p.tick(dt)
    }

    private fun updateParticles(dt: Float) {
        val iterator = particles.iterator()
        while (iterator.hasNext()) {
            val p = iterator.next()
            updateParticle(p, dt)
            if (!p.alive) iterator.remove()
        }
    }

    /** 上游 applyLocalSpaceOnSpawn：按局部空间配置决定粒子留在定位器、脱离到第一人称基准空间，还是投递到世界 */
    private fun applyLocalSpaceOnSpawn(p: SnowstormParticle) {
        val effectiveLocalPos = if (fpMode) fpLocalPosition else localPosition
        val effectiveLocalRot = if (fpMode) fpLocalRotation else localRotation
        val localScale = extractScale(emitterTransform)
        val worldScale = localScale * worldParticleScale
        val temp = Vector4f()
        if (!effectiveLocalPos || (fpMode && fpToWorld)) {
            p.spawnScale = worldScale
            worldTransform.transform(temp.set(p.x, p.y, p.z, 1f))
            p.x = temp.x; p.y = temp.y; p.z = temp.z
            p.worldSpace = true
            if (!effectiveLocalRot) {
                transformVelocityLinear(p, worldTransform)
            } else {
                p.vx *= worldScale; p.vy *= worldScale; p.vz *= worldScale
            }
        } else if (fpMode) {
            p.spawnScale = localScale
            emitterTransform.transform(temp.set(p.x, p.y, p.z, 1f))
            p.x = temp.x; p.y = temp.y; p.z = temp.z
            p.fpDetached = true
            if (!effectiveLocalRot) {
                transformVelocityRotation(p, emitterTransform, localScale)
            } else {
                p.vx *= localScale; p.vy *= localScale; p.vz *= localScale
            }
        } else {
            p.spawnScale = localScale
        }
    }

    public companion object {
        public const val MAX_PARTICLES: Int = 4096

        internal fun extractScale(m: Matrix4f): Float = sqrt(m.m00() * m.m00() + m.m01() * m.m01() + m.m02() * m.m02())

        private fun transformVelocityLinear(p: SnowstormParticle, m: Matrix4f) {
            val vx = m.m00() * p.vx + m.m10() * p.vy + m.m20() * p.vz
            val vy = m.m01() * p.vx + m.m11() * p.vy + m.m21() * p.vz
            val vz = m.m02() * p.vx + m.m12() * p.vy + m.m22() * p.vz
            p.vx = vx; p.vy = vy; p.vz = vz
        }

        private fun transformVelocityRotation(p: SnowstormParticle, m: Matrix4f, scale: Float) {
            val s0 = sqrt(m.m00() * m.m00() + m.m01() * m.m01() + m.m02() * m.m02())
            val s1 = sqrt(m.m10() * m.m10() + m.m11() * m.m11() + m.m12() * m.m12())
            val s2 = sqrt(m.m20() * m.m20() + m.m21() * m.m21() + m.m22() * m.m22())
            if (s0 <= 1e-6f || s1 <= 1e-6f || s2 <= 1e-6f) return
            val rx = (m.m00() / s0) * p.vx + (m.m10() / s1) * p.vy + (m.m20() / s2) * p.vz
            val ry = (m.m01() / s0) * p.vx + (m.m11() / s1) * p.vy + (m.m21() / s2) * p.vz
            val rz = (m.m02() / s0) * p.vx + (m.m12() / s1) * p.vy + (m.m22() / s2) * p.vz
            p.vx = rx * scale; p.vy = ry * scale; p.vz = rz * scale
        }

        /** 与法线正交的两条基向量 (u, v) */
        private fun discBasis(normal: FloatArray): FloatArray {
            var nx = normal[0]
            var ny = normal[1]
            var nz = normal[2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len < 1e-6f) { nx = 0f; ny = 1f; nz = 0f } else { nx /= len; ny /= len; nz /= len }
            // 选一个不平行的辅助轴
            val ax = if (kotlin.math.abs(nx) < 0.9f) 1f else 0f
            val ay = if (ax == 1f) 0f else 1f
            val az = 0f
            var ux = ay * nz - az * ny
            var uy = az * nx - ax * nz
            var uz = ax * ny - ay * nx
            val ul = sqrt(ux * ux + uy * uy + uz * uz)
            ux /= ul; uy /= ul; uz /= ul
            val vx = ny * uz - nz * uy
            val vy = nz * ux - nx * uz
            val vz = nx * uy - ny * ux
            return floatArrayOf(ux, uy, uz, vx, vy, vz)
        }
    }
}
