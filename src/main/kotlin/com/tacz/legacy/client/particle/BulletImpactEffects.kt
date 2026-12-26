package com.tacz.legacy.client.particle

import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoDisplay
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoParticle
import com.tacz.legacy.client.resource.pojo.display.ammo.HitSurfaceParticle
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay
import com.tacz.legacy.common.block.LegacyTargetBlock
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.entity.EntityKineticBullet
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.util.ColorHex
import net.minecraft.block.Block
import net.minecraft.block.state.IBlockState
import net.minecraft.client.Minecraft
import net.minecraft.client.particle.Particle
import net.minecraft.util.EnumFacing
import net.minecraft.util.EnumParticleTypes
import net.minecraft.util.SoundCategory
import net.minecraft.util.SoundEvent
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Vec3d
import net.minecraft.world.World
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import java.util.Random
import kotlin.math.abs
import kotlin.math.tan

/**
 * 1.13+ 粒子 id → 1.12 粒子类型。1.12 没有营火烟，用 cloud 近似（参见 docs/REFACTORING.md P8）。
 */
internal object LegacyParticleNames {
    enum class Kind { SIMPLE, BLOCK_STATE }

    /** @param defaultColor 包未指定颜色时使用（营火烟在 1.12 用 cloud 近似，染成灰色） */
    class Resolved(val type: EnumParticleTypes, val kind: Kind, val defaultColor: FloatArray? = null)

    private val CAMPFIRE_SMOKE_GREY = floatArrayOf(0.6f, 0.6f, 0.6f)

    private val MODERN_TO_LEGACY: Map<String, EnumParticleTypes> = mapOf(
        "cloud" to EnumParticleTypes.CLOUD,
        "end_rod" to EnumParticleTypes.END_ROD,
        "smoke" to EnumParticleTypes.SMOKE_NORMAL,
        "large_smoke" to EnumParticleTypes.SMOKE_LARGE,
        "campfire_cosy_smoke" to EnumParticleTypes.CLOUD,
        "campfire_signal_smoke" to EnumParticleTypes.CLOUD,
        "white_smoke" to EnumParticleTypes.CLOUD,
        "mycelium" to EnumParticleTypes.TOWN_AURA,
        "poof" to EnumParticleTypes.EXPLOSION_NORMAL,
        "explosion" to EnumParticleTypes.EXPLOSION_LARGE,
        "explosion_emitter" to EnumParticleTypes.EXPLOSION_HUGE,
        "flame" to EnumParticleTypes.FLAME,
        "soul_fire_flame" to EnumParticleTypes.FLAME,
        "small_flame" to EnumParticleTypes.FLAME,
        "lava" to EnumParticleTypes.LAVA,
        "dust" to EnumParticleTypes.REDSTONE,
        "dust_color_transition" to EnumParticleTypes.REDSTONE,
        "bubble" to EnumParticleTypes.WATER_BUBBLE,
        "splash" to EnumParticleTypes.WATER_SPLASH,
        "rain" to EnumParticleTypes.WATER_DROP,
        "crit" to EnumParticleTypes.CRIT,
        "enchanted_hit" to EnumParticleTypes.CRIT_MAGIC,
        "firework" to EnumParticleTypes.FIREWORKS_SPARK,
        "electric_spark" to EnumParticleTypes.FIREWORKS_SPARK,
        "witch" to EnumParticleTypes.SPELL_WITCH,
        "portal" to EnumParticleTypes.PORTAL,
        "note" to EnumParticleTypes.NOTE,
        "heart" to EnumParticleTypes.HEART,
        "snowflake" to EnumParticleTypes.SNOW_SHOVEL,
        "item_snowball" to EnumParticleTypes.SNOWBALL,
        "dripping_water" to EnumParticleTypes.DRIP_WATER,
        "dripping_lava" to EnumParticleTypes.DRIP_LAVA,
        "smoke_large" to EnumParticleTypes.SMOKE_LARGE,
    )

    fun resolve(raw: String?): Resolved? {
        if (raw.isNullOrBlank()) return null
        val first = raw.trim().split(Regex("\\s+"), limit = 2)[0].lowercase()
        val colon = first.indexOf(':')
        if (colon >= 0 && first.substring(0, colon) != "minecraft") return null
        val name = if (colon >= 0) first.substring(colon + 1) else first
        when (name) {
            "block", "blockcrack", "block_marker" -> return Resolved(EnumParticleTypes.BLOCK_CRACK, Kind.BLOCK_STATE)
            "falling_dust", "falling_dust_block" -> return Resolved(EnumParticleTypes.FALLING_DUST, Kind.BLOCK_STATE)
            "item" -> return null
        }
        if (name == "campfire_cosy_smoke" || name == "campfire_signal_smoke") {
            return Resolved(EnumParticleTypes.CLOUD, Kind.SIMPLE, CAMPFIRE_SMOKE_GREY)
        }
        MODERN_TO_LEGACY[name]?.let { return Resolved(it, Kind.SIMPLE) }
        return EnumParticleTypes.getByName(name)?.let { Resolved(it, Kind.SIMPLE) }
    }
}

/** 子弹关联的枪/弹药显示（上游按 gunDisplayId + gunId 解析，再退回弹药） */
@SideOnly(Side.CLIENT)
internal object BulletDisplayLookup {
    fun gunDisplay(gunDisplayId: String?, gunId: String?): GunDisplay? {
        val displayId = gunDisplayId?.let { runCatching { net.minecraft.util.ResourceLocation(it) }.getOrNull() }
        displayId?.let { TACZClientAssetManager.getGunDisplay(it) }?.let { return it }
        val gun = gunId?.let { runCatching { net.minecraft.util.ResourceLocation(it) }.getOrNull() } ?: return null
        val resolved = TACZGunPackPresentation.resolveGunDisplayId(TACZGunPackRuntimeRegistry.getSnapshot(), gun) ?: return null
        return TACZClientAssetManager.getGunDisplay(resolved)
    }

    fun ammoDisplay(ammoId: String?): AmmoDisplay? {
        val ammo = ammoId?.let { runCatching { net.minecraft.util.ResourceLocation(it) }.getOrNull() } ?: return null
        val displayId = TACZGunPackPresentation.resolveAmmoDisplayId(TACZGunPackRuntimeRegistry.getSnapshot(), ammo) ?: return null
        return TACZClientAssetManager.getAmmoDisplay(displayId)
    }

    /** 弹孔颜色：枪的 tracer_color 优先，其次弹药（默认白） */
    fun tracerColor(gunDisplay: GunDisplay?, ammoDisplay: AmmoDisplay?): FloatArray {
        val text = gunDisplay?.gunAmmo?.tracerColor?.takeIf { it.isNotBlank() } ?: ammoDisplay?.tracerColor
        if (text.isNullOrBlank()) return floatArrayOf(1f, 1f, 1f)
        return colorFloats(text) ?: floatArrayOf(1f, 1f, 1f)
    }

    fun colorFloats(text: String): FloatArray? {
        val rgb = runCatching { ColorHex.colorTextToRgbInt(text) }.getOrNull() ?: return null
        return floatArrayOf((rgb shr 16 and 0xFF) / 255f, (rgb shr 8 and 0xFF) / 255f, (rgb and 0xFF) / 255f)
    }

    /** 上游 isBulletHoleEnabled：枪显示的 enable_bullet_hole 优先 */
    fun bulletHoleEnabled(gunDisplay: GunDisplay?, ammoDisplay: AmmoDisplay?): Boolean =
        gunDisplay?.gunAmmo?.bulletHoleEnabled ?: ammoDisplay?.isBulletHoleEnabled ?: true
}

/** 上游 HitBlockEffectHandler：命中方块后的粒子、音效、弹孔 */
@SideOnly(Side.CLIENT)
internal object HitBlockEffectHandler {
    private val FOCUSED_SMOKE: Boolean = java.lang.Boolean.getBoolean("tacz.focusedSmoke")
    private const val MAX_HIT_STEP_SOUND_DISTANCE_SQR = 64.0 * 64.0
    private val stepSoundLimits = HashMap<SoundEvent, LongArray>()

    fun handle(world: World, hitPos: Vec3d, face: EnumFacing, blockPos: BlockPos, ammoId: String?, gunId: String?, gunDisplayId: String?, incendiary: Boolean) {
        val state = world.getBlockState(blockPos)
        if (state.block is LegacyTargetBlock || shouldRemove(world, blockPos, state, hitPos)) return
        val gunDisplay = BulletDisplayLookup.gunDisplay(gunDisplayId, gunId)
        val ammoDisplay = BulletDisplayLookup.ammoDisplay(ammoId)
        HitSurfaceParticleSpawner.spawn(world, hitPos, face, state, gunDisplay, ammoDisplay, incendiary)
        playHitBlockStepSound(world, state, blockPos, hitPos)
        if (FOCUSED_SMOKE) {
            com.tacz.legacy.TACZLegacy.logger.info(
                "[FocusedSmoke] HIT_BLOCK_EFFECT ammo={} block={} hole={} extra={} blockParticles={} incendiary={}",
                ammoId, state.block.registryName, BulletDisplayLookup.bulletHoleEnabled(gunDisplay, ammoDisplay),
                (gunDisplay?.gunAmmo?.hitSurfaceParticles ?: ammoDisplay?.hitSurfaceParticles)?.joinToString(",") { it.name } ?: "none",
                ammoDisplay?.hitBlockParticleCount ?: 3, incendiary,
            )
        }
        if (BulletDisplayLookup.bulletHoleEnabled(gunDisplay, ammoDisplay)) {
            val color = BulletDisplayLookup.tracerColor(gunDisplay, ammoDisplay)
            Minecraft.getMinecraft().effectRenderer.addEffect(
                BulletHoleParticle(world, hitPos.x, hitPos.y, hitPos.z, face, blockPos, state, color[0], color[1], color[2]),
            )
        }
    }

    /** 方块已变成空气，或命中点已不在碰撞箱附近（方块被替换）时不生成 */
    internal fun shouldRemove(world: World, blockPos: BlockPos, state: IBlockState, hitPos: Vec3d): Boolean {
        if (state.block.isAir(state, world, blockPos)) return true
        val box = state.getCollisionBoundingBox(world, blockPos) ?: return true
        if (box == Block.NULL_AABB) return true
        return !box.offset(blockPos).intersects(AxisAlignedBB(hitPos.x - 0.1, hitPos.y - 0.1, hitPos.z - 0.1, hitPos.x + 0.1, hitPos.y + 0.1, hitPos.z + 0.1))
    }

    /** 上游：方块踏步音，音量 ×0.6，音调 ±10%，64 格内、同一音效每 tick 最多 1 次 */
    private fun playHitBlockStepSound(world: World, state: IBlockState, blockPos: BlockPos, hitPos: Vec3d) {
        val player = Minecraft.getMinecraft().player ?: return
        if (player.getDistanceSq(hitPos.x, hitPos.y, hitPos.z) > MAX_HIT_STEP_SOUND_DISTANCE_SQR) return
        val soundType = state.block.getSoundType(state, world, blockPos, null)
        val sound = soundType.stepSound
        val time = world.totalWorldTime
        val limit = stepSoundLimits[sound]
        if (limit != null && limit[0] == time) return
        stepSoundLimits[sound] = longArrayOf(time)
        world.playSound(
            hitPos.x, hitPos.y, hitPos.z, sound, SoundCategory.BLOCKS,
            soundType.getVolume() * 0.6f, soundType.getPitch() * (0.9f + world.rand.nextFloat() * 0.2f), false,
        )
    }
}

/** 上游 HitSurfaceParticleSpawner：方块碎屑（可按弹药调数量，燃烧弹换岩浆）+ 显示配置的额外粒子 */
@SideOnly(Side.CLIENT)
internal object HitSurfaceParticleSpawner {
    private const val MAX_BLOCK_PARTICLE_COUNT = 32
    private const val MAX_DISPLAY_PARTICLE_COUNT_PER_HIT = 64
    private const val DEFAULT_SURFACE_OFFSET = 0.03f
    private const val DEFAULT_RANDOM_OFFSET = 0.01f
    private const val DEFAULT_BLOCK_PARTICLE_COUNT = 3
    private const val DEFAULT_BLOCK_NORMAL_SPEED = 0.14f
    private const val DEFAULT_BLOCK_RANDOM_SPEED = 0.015f
    private const val DEFAULT_BLOCK_SPREAD_ANGLE = 30.0f

    fun spawn(world: World, hitPos: Vec3d, face: EnumFacing, state: IBlockState, gunDisplay: GunDisplay?, ammoDisplay: AmmoDisplay?, incendiary: Boolean) {
        val config = LegacyConfigManager.client
        if (!config.hitParticleEnable || !isCloseEnough(hitPos, config.hitParticleMaxDistance)) return
        val random = world.rand
        val configured = ammoDisplay?.hitBlockParticleCount
        val count = if (configured == null) DEFAULT_BLOCK_PARTICLE_COUNT else minOf(configured, MAX_BLOCK_PARTICLE_COUNT)
        val stateId = Block.getStateId(state)
        repeat(count.coerceAtLeast(0)) {
            val pos = randomPosition(random, hitPos, face, DEFAULT_SURFACE_OFFSET, DEFAULT_RANDOM_OFFSET)
            val speed = randomVelocity(random, face, DEFAULT_BLOCK_NORMAL_SPEED, DEFAULT_BLOCK_RANDOM_SPEED, DEFAULT_BLOCK_SPREAD_ANGLE)
            if (incendiary) {
                spawnParticle(EnumParticleTypes.LAVA, pos, speed)
            } else {
                spawnParticle(EnumParticleTypes.BLOCK_CRACK, pos, speed, stateId)
            }
        }
        if (!config.hitExtraParticleEnable) return
        val particles = gunDisplay?.gunAmmo?.hitSurfaceParticles ?: ammoDisplay?.hitSurfaceParticles ?: return
        var remaining = MAX_DISPLAY_PARTICLE_COUNT_PER_HIT
        for (particle in particles) {
            remaining -= spawnDisplayParticle(random, state, hitPos, face, particle, remaining)
            if (remaining <= 0) return
        }
    }

    private fun isCloseEnough(hitPos: Vec3d, maxDistance: Int): Boolean {
        if (maxDistance <= 0) return true
        val player = Minecraft.getMinecraft().player ?: return false
        return player.getDistanceSq(hitPos.x, hitPos.y, hitPos.z) <= maxDistance.toDouble() * maxDistance
    }

    private fun spawnDisplayParticle(random: Random, state: IBlockState, hitPos: Vec3d, face: EnumFacing, particle: HitSurfaceParticle, maxCount: Int): Int {
        if (maxCount <= 0) return 0
        val resolved = LegacyParticleNames.resolve(particle.name) ?: return 0
        val count = minOf(randomCount(random, particle), maxCount)
        val args = if (resolved.kind == LegacyParticleNames.Kind.BLOCK_STATE) intArrayOf(Block.getStateId(state)) else IntArray(0)
        var spawned = 0
        repeat(count) {
            val pos = randomPosition(random, hitPos, face, particle.surfaceOffset, particle.randomOffset)
            val speed = randomVelocity(random, face, particle.normalSpeed, particle.randomSpeed, particle.spreadAngle)
            val result = spawnParticle(resolved.type, pos, speed, *args) ?: return@repeat
            resolved.defaultColor?.let { result.setRBGColorF(it[0], it[1], it[2]) }
            applyOverrides(result, particle)
            spawned++
        }
        return spawned
    }

    internal fun randomCount(random: Random, particle: HitSurfaceParticle): Int {
        var min = particle.countMin
        var max = particle.countMax
        if (max < min) { val swap = min; min = max; max = swap }
        if (max == min) return min
        return min + random.nextInt(max - min + 1)
    }

    private fun applyOverrides(result: Particle, particle: HitSurfaceParticle) {
        result.setMaxAge(particle.lifeTime)
        particle.color?.takeIf { it.isNotBlank() }?.let { text ->
            BulletDisplayLookup.colorFloats(text)?.let { result.setRBGColorF(it[0], it[1], it[2]) }
        }
        val scale = particle.scale
        if (scale != null && scale > 0f) result.multipleParticleScaleBy(scale)
    }

    internal fun randomPosition(random: Random, hitPos: Vec3d, face: EnumFacing, surfaceOffset: Float, randomOffset: Float): Vec3d {
        val ox = if (randomOffset == 0f) 0.0 else random.nextGaussian() * randomOffset
        val oy = if (randomOffset == 0f) 0.0 else random.nextGaussian() * randomOffset
        val oz = if (randomOffset == 0f) 0.0 else random.nextGaussian() * randomOffset
        return Vec3d(
            hitPos.x + face.xOffset * surfaceOffset + ox,
            hitPos.y + face.yOffset * surfaceOffset + oy,
            hitPos.z + face.zOffset * surfaceOffset + oz,
        )
    }

    /** 沿法线的圆锥（半角 spread）+ 各向随机 */
    internal fun randomVelocity(random: Random, face: EnumFacing, normalSpeed: Float, randomSpeed: Float, spreadAngle: Float): Vec3d {
        val normal = Vec3d(face.xOffset.toDouble(), face.yOffset.toDouble(), face.zOffset.toDouble()).normalize()
        val tangent = if (abs(normal.y) > 0.9) Vec3d(1.0, 0.0, 0.0) else normal.crossProduct(Vec3d(0.0, 1.0, 0.0)).normalize()
        val bitangent = normal.crossProduct(tangent).normalize()
        val spread = tan(Math.toRadians(spreadAngle.toDouble()))
        val cone = normal
            .add(tangent.scale(random.nextGaussian() * spread))
            .add(bitangent.scale(random.nextGaussian() * spread))
            .normalize()
            .scale(normalSpeed.toDouble())
        return cone.add(Vec3d(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).scale(randomSpeed.toDouble()))
    }

    internal fun spawnParticle(type: EnumParticleTypes, pos: Vec3d, speed: Vec3d, vararg args: Int): Particle? =
        Minecraft.getMinecraft().effectRenderer.spawnEffectParticle(type.particleID, pos.x, pos.y, pos.z, speed.x, speed.y, speed.z, *args)
}

/** 上游 AmmoParticleSpawner：子弹飞行拖尾（枪的 ammo.particle 优先，其次弹药），水中冒泡 */
@SideOnly(Side.CLIENT)
internal object AmmoParticleSpawner {
    fun tick(bullet: EntityKineticBullet) {
        val gunDisplay = BulletDisplayLookup.gunDisplay(bullet.gunDisplayId.toString(), bullet.gunId.toString())
        val particle = gunDisplay?.gunAmmo?.particle ?: BulletDisplayLookup.ammoDisplay(bullet.ammoId.toString())?.particle
        if (particle != null) spawnTrail(bullet, particle)
    }

    private fun spawnTrail(bullet: EntityKineticBullet, particle: AmmoParticle) {
        val resolved = LegacyParticleNames.resolve(particle.name) ?: return
        if (resolved.kind != LegacyParticleNames.Kind.SIMPLE) return
        val count = particle.count
        val delta = particle.delta
        val speed = particle.speed
        val lifeTime = particle.lifeTime
        if (count <= 0) {
            HitSurfaceParticleSpawner.spawnParticle(
                resolved.type, Vec3d(bullet.posX, bullet.posY, bullet.posZ),
                Vec3d(speed * delta.x().toDouble(), speed * delta.y().toDouble(), speed * delta.z().toDouble()),
            )?.let { applyTrailOverrides(it, resolved, lifeTime) }
            return
        }
        val random = bullet.world.rand
        val owner = bullet.getThrower()
        repeat(count) {
            val along = random.nextDouble()
            val x = bullet.posX + random.nextGaussian() * delta.x() + along * bullet.motionX
            val y = bullet.posY + random.nextGaussian() * delta.y() + along * bullet.motionY
            val z = bullet.posZ + random.nextGaussian() * delta.z() + along * bullet.motionZ
            // 太靠近射手时不生成，免得糊在镜头前
            if (owner == null || owner.getDistanceSq(x, y, z) > 9.0) {
                HitSurfaceParticleSpawner.spawnParticle(
                    resolved.type, Vec3d(x, y, z),
                    Vec3d(random.nextGaussian() * speed, random.nextGaussian() * speed, random.nextGaussian() * speed),
                )?.let { applyTrailOverrides(it, resolved, lifeTime) }
            }
        }
    }

    private fun applyTrailOverrides(particle: Particle, resolved: LegacyParticleNames.Resolved, lifeTime: Int) {
        particle.setMaxAge(lifeTime)
        resolved.defaultColor?.let { particle.setRBGColorF(it[0], it[1], it[2]) }
    }

    /** 上游：子弹在水中每 tick 4 个气泡 */
    fun spawnBubbles(bullet: EntityKineticBullet, nextX: Double, nextY: Double, nextZ: Double, mx: Double, my: Double, mz: Double) {
        repeat(4) {
            bullet.world.spawnParticle(EnumParticleTypes.WATER_BUBBLE, nextX - mx * 0.25, nextY - my * 0.25, nextZ - mz * 0.25, mx, my, mz)
        }
    }
}
