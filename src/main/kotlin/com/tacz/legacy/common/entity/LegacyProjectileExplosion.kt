package com.tacz.legacy.common.entity

import com.google.common.collect.Sets
import com.tacz.legacy.addon.tweaks.GunValue
import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.integration.srparasites.ParasiteAdaptationCompat
import net.minecraft.block.material.Material
import net.minecraft.enchantment.EnchantmentProtection
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.item.EntityTNTPrimed
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.network.play.server.SPacketExplosion
import net.minecraft.util.DamageSource
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.MathHelper
import net.minecraft.util.math.Vec3d
import net.minecraft.world.Explosion
import net.minecraft.world.World
import net.minecraft.world.WorldServer
import net.minecraftforge.event.ForgeEventFactory
import kotlin.math.sqrt

/** 弹药爆炸入口，与上游 ExplodeUtil.createExplosion 一致。 */
internal object LegacyProjectileExplosionHelper {
    internal fun createExplosion(
        owner: Entity?,
        exploder: Entity,
        x: Double,
        y: Double,
        z: Double,
        damage: Float,
        radius: Float,
        knockback: Boolean,
        destroyBlock: Boolean,
        adaptationName: String,
    ) {
        // 半径无效时跳过爆炸，避免伤害和击退计算出现 NaN
        if (!radius.isFinite() || radius <= 0.0f) {
            return
        }
        val worldServer = exploder.world as? WorldServer ?: return
        val config = LegacyConfigManager.common
        val damagesTerrain = destroyBlock && config.explosiveAmmoDestroysBlock
        val explosion = LegacyProjectileExplosion(
            world = worldServer,
            owner = owner,
            exploder = exploder,
            centerX = x,
            centerY = y,
            centerZ = z,
            damagePower = damage.coerceAtLeast(0.0f),
            radius = radius,
            applyKnockback = knockback && config.explosiveAmmoKnockBack,
            causesFire = config.explosiveAmmoFire,
            damagesTerrain = damagesTerrain,
            adaptationName = adaptationName,
        )
        if (ForgeEventFactory.onExplosionStart(worldServer, explosion)) {
            return
        }
        explosion.doExplosionA()
        explosion.doExplosionB(false)
        if (!damagesTerrain) {
            explosion.clearAffectedBlockPositions()
        }
        // 只有在可见距离（ExplosiveAmmoVisibleDistance）内的玩家收到爆炸效果
        val visibleDistance = config.explosiveAmmoVisibleDistance.toDouble()
        for (player in worldServer.playerEntities) {
            if (sqrt(player.getDistanceSq(x, y, z)) < visibleDistance) {
                (player as EntityPlayerMP).connection.sendPacket(
                    SPacketExplosion(x, y, z, radius, explosion.getAffectedBlockPositions(), explosion.playerKnockbackMap[player]),
                )
            }
        }
    }
}

/**
 * 弹药爆炸，与上游 ProjectileExplosion 一致：
 * 只搜索半径 +1 范围内的实体；生物取命中箱 15 个采样点中爆心能直接看到的最近一点，
 * 伤害 = (1 − 距离 / 半径) × 威力，所有采样点都被方块挡住时不受伤害；
 * 击退倍率 = 威力 × 2 × 半径 / 500。
 */
internal class LegacyProjectileExplosion(
    private val world: World,
    private val owner: Entity?,
    private val exploder: Entity,
    private val centerX: Double,
    private val centerY: Double,
    private val centerZ: Double,
    private val damagePower: Float,
    private val radius: Float,
    private val applyKnockback: Boolean,
    causesFire: Boolean,
    damagesTerrain: Boolean,
    /** SRP 的寄生体用什么名称适应这次爆炸（与子弹相同） */
    private val adaptationName: String,
) : Explosion(world, exploder, centerX, centerY, centerZ, radius, causesFire, damagesTerrain) {
    private val center: Vec3d = Vec3d(centerX, centerY, centerZ)

    override fun getExplosivePlacedBy(): EntityLivingBase? {
        return owner as? EntityLivingBase ?: super.getExplosivePlacedBy()
    }

    override fun doExplosionA() {
        if (!radius.isFinite() || radius <= 0.0f) {
            return
        }
        collectAffectedBlocks()
        val minX = MathHelper.floor(centerX - radius - 1.0)
        val maxX = MathHelper.floor(centerX + radius + 1.0)
        val minY = MathHelper.floor(centerY - radius - 1.0)
        val maxY = MathHelper.floor(centerY + radius + 1.0)
        val minZ = MathHelper.floor(centerZ - radius - 1.0)
        val maxZ = MathHelper.floor(centerZ + radius + 1.0)
        val doubledRadius = radius * 2.0
        val nearbyEntities = world.getEntitiesWithinAABBExcludingEntity(
            exploder,
            AxisAlignedBB(minX.toDouble(), minY.toDouble(), minZ.toDouble(), maxX.toDouble(), maxY.toDouble(), maxZ.toDouble()),
        )
        ForgeEventFactory.onExplosionDetonate(world, this, nearbyEntities, doubledRadius)

        // 多部件实体（末影龙等）的各部件都会出现在列表中且会把伤害转发给本体；
        // 按距离从近到远处理，每只生物只结算一次（取离爆心最近的部件），关闭 MultiPartHitOnce 时与上游一样逐个结算。
        // 有部件在范围内时本体自身不直接结算（末影龙本体会忽略非荆棘伤害，伤害必须经由部件）
        val rootByEntity = nearbyEntities.associateWith { MultiPartTargets.rootOf(it, nearbyEntities) }
        val ownersWithPartsInRange = rootByEntity.filter { (entity, root) -> entity !== root }.values.mapTo(HashSet()) { it.entityId }
        val affectedCreatures = HashSet<Int>()
        val ordered = nearbyEntities.sortedBy { it.getDistanceSq(centerX, centerY, centerZ) }
        val knockbackScale = damagePower * doubledRadius / 500.0
        for (entity in ordered) {
            if (entity.isImmuneToExplosions || BulletHitRules.isDamageIgnored(entity)) {
                continue
            }
            val root = rootByEntity.getValue(entity)
            if (root === entity && entity.entityId in ownersWithPartsInRange && MultiPartTargets.isHitOnce(root)) {
                continue
            }
            val creature = MultiPartTargets.creatureOf(entity, root).entityId
            if (creature in affectedCreatures) {
                continue
            }
            val hit = measure(entity, doubledRadius) ?: continue
            affectedCreatures += creature
            var impact = 1.0 - hit.strength
            val source = DamageSource.causeExplosionDamage(this)
            ParasiteAdaptationCompat.attack(root, source, adaptationName) {
                val damage = (impact * damagePower).toFloat()
                entity.attackEntityFrom(source, if (entity is EntityPlayer) Tweaks.eval(GunValue.PLAYER_DAMAGE, damage) else damage)
            }
            if (entity is EntityLivingBase) {
                impact = EnchantmentProtection.getBlastDamageReduction(entity, impact)
            }
            if (!applyKnockback) {
                continue
            }
            val pushX = hit.dirX * impact * knockbackScale
            val pushY = hit.dirY * impact * knockbackScale
            val pushZ = hit.dirZ * impact * knockbackScale
            entity.motionX += pushX
            entity.motionY += pushY
            entity.motionZ += pushZ
            if (entity is EntityPlayer) {
                // 玩家的击退与原版一样只通过 SPacketExplosion 下发；若同时标记 velocityChanged，
                // 客户端会再收到一次速度同步，导致玩家受到双倍击退
                if (!entity.isSpectator && (!entity.isCreative || !entity.capabilities.isFlying)) {
                    playerKnockbackMap[entity] = Vec3d(pushX, pushY, pushZ)
                }
            } else {
                entity.velocityChanged = true
            }
        }
    }

    /** @param strength 0 在爆心、1 在半径边缘 */
    internal class Hit(val strength: Double, val dirX: Double, val dirY: Double, val dirZ: Double)

    /** 上游的距离与方向计算；超出半径或完全被挡住时返回 null */
    internal fun measure(entity: Entity, doubledRadius: Double): Hit? {
        var deltaX: Double
        var deltaY: Double
        var deltaZ: Double
        val strength: Double
        if (entity !is EntityLivingBase) {
            strength = sqrt(entity.getDistanceSq(centerX, centerY, centerZ)) * 2.0 / doubledRadius
            deltaX = entity.posX - centerX
            deltaY = (if (entity is EntityTNTPrimed) entity.posY else entity.posY + entity.eyeHeight) - centerY
            deltaZ = entity.posZ - centerZ
        } else {
            val box = BulletHitboxHelper.fixedBoundingBox(entity, owner)
            val midX = (box.maxX + box.minX) / 2.0
            val midY = (box.maxY + box.minY) / 2.0
            val midZ = (box.maxZ + box.minZ) / 2.0
            var minDistance = doubledRadius
            for (point in samplePoints(box, midX, midY, midZ)) {
                if (!BulletBlockRayTrace.isBlocked(world, center, point)) {
                    minDistance = minOf(minDistance, center.distanceTo(point))
                }
            }
            strength = minDistance * 2.0 / doubledRadius
            deltaX = midX - centerX
            deltaY = midY - centerY
            deltaZ = midZ - centerZ
        }
        if (strength > 1.0) {
            return null
        }
        val distance = sqrt(deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ)
        if (distance != 0.0) {
            deltaX /= distance
            deltaY /= distance
            deltaZ /= distance
        }
        return Hit(strength, deltaX, deltaY, deltaZ)
    }

    /** 命中箱 8 个角、6 个面中心与中心点 */
    private fun samplePoints(box: AxisAlignedBB, midX: Double, midY: Double, midZ: Double): List<Vec3d> = listOf(
        Vec3d(box.minX, box.minY, box.minZ),
        Vec3d(box.minX, box.minY, box.maxZ),
        Vec3d(box.minX, box.maxY, box.minZ),
        Vec3d(box.maxX, box.minY, box.minZ),
        Vec3d(box.minX, box.maxY, box.maxZ),
        Vec3d(box.maxX, box.minY, box.maxZ),
        Vec3d(box.maxX, box.maxY, box.minZ),
        Vec3d(box.maxX, box.maxY, box.maxZ),
        Vec3d(box.minX, midY, midZ),
        Vec3d(box.maxX, midY, midZ),
        Vec3d(midX, box.minY, midZ),
        Vec3d(midX, box.maxY, midZ),
        Vec3d(midX, midY, box.minZ),
        Vec3d(midX, midY, box.maxZ),
        Vec3d(midX, midY, midZ),
    )

    private fun collectAffectedBlocks() {
        val affectedBlocks = Sets.newHashSet<BlockPos>()
        for (xIndex in 0 until 16) {
            for (yIndex in 0 until 16) {
                for (zIndex in 0 until 16) {
                    if (xIndex != 0 && xIndex != 15 && yIndex != 0 && yIndex != 15 && zIndex != 0 && zIndex != 15) {
                        continue
                    }
                    var dx = (xIndex.toFloat() / 15.0f * 2.0f - 1.0f).toDouble()
                    var dy = (yIndex.toFloat() / 15.0f * 2.0f - 1.0f).toDouble()
                    var dz = (zIndex.toFloat() / 15.0f * 2.0f - 1.0f).toDouble()
                    val directionLength = sqrt(dx * dx + dy * dy + dz * dz)
                    dx /= directionLength
                    dy /= directionLength
                    dz /= directionLength
                    var remaining = radius * (0.7f + world.rand.nextFloat() * 0.6f)
                    var currentX = centerX
                    var currentY = centerY
                    var currentZ = centerZ

                    while (remaining > 0.0f) {
                        val blockPos = BlockPos(currentX, currentY, currentZ)
                        if (world.isOutsideBuildHeight(blockPos)) {
                            break
                        }
                        val blockState = world.getBlockState(blockPos)
                        if (blockState.material != Material.AIR) {
                            val resistance = exploder.getExplosionResistance(this, world, blockPos, blockState)
                            remaining -= (resistance + 0.3f) * 0.3f
                        }
                        if (remaining > 0.0f && exploder.canExplosionDestroyBlock(this, world, blockPos, blockState, remaining)) {
                            affectedBlocks.add(blockPos)
                        }
                        currentX += dx * 0.30000001192092896
                        currentY += dy * 0.30000001192092896
                        currentZ += dz * 0.30000001192092896
                        remaining -= 0.22500001f
                    }
                }
            }
        }
        // 必须写成方法调用：属性写法会编译成直接读取私有字段，开发环境里它被其他模组的 AT 公开，发布后会抛 IllegalAccessError
        getAffectedBlockPositions().addAll(affectedBlocks)
    }
}
