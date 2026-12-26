package com.tacz.legacy.common.entity

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.event.EntityHurtByGunEvent
import com.tacz.legacy.api.event.EntityKillByGunEvent
import com.tacz.legacy.client.particle.LegacyBulletClientEffects
import com.tacz.legacy.common.block.LegacyTargetBlock
import com.tacz.legacy.common.resource.BulletCombatData
import com.tacz.legacy.common.resource.DistanceDamagePoint
import com.tacz.legacy.common.config.HeadShotAabbConfigRead
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.registry.LegacySoundEvents
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageBulletHitBlock
import com.tacz.legacy.common.network.message.event.ServerMessageGunHurt
import com.tacz.legacy.common.network.message.event.ServerMessageGunKill
import io.netty.buffer.ByteBuf
import net.minecraft.block.BlockGlass
import net.minecraft.block.BlockLeaves
import net.minecraft.block.BlockPane
import net.minecraft.block.BlockStainedGlass
import net.minecraft.block.material.Material
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityList
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.item.EntityMinecartEmpty
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.item.ItemStack
import net.minecraft.entity.projectile.EntityThrowable
import net.minecraft.entity.SharedMonsterAttributes
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagList
import net.minecraft.init.Blocks
import net.minecraft.util.DamageSource
import net.minecraft.util.EntityDamageSource
import net.minecraft.util.EntityDamageSourceIndirect
import net.minecraft.util.ResourceLocation
import net.minecraft.util.SoundCategory
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.MathHelper
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.math.Vec3d
import net.minecraft.world.World
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.event.ForgeEventFactory
import net.minecraftforge.event.world.BlockEvent
import net.minecraftforge.fml.common.registry.EntityEntry
import net.minecraftforge.fml.common.registry.EntityEntryBuilder
import net.minecraftforge.fml.common.registry.IEntityAdditionalSpawnData
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import net.minecraftforge.registries.IForgeRegistry
import org.joml.Vector3d
import org.joml.Vector3f
import kotlin.math.max
import kotlin.math.sqrt

internal object LegacyEntities {
    internal val BULLET: EntityEntry = EntityEntryBuilder.create<EntityKineticBullet>()
        .entity(EntityKineticBullet::class.java)
        .id(ResourceLocation(TACZLegacy.MOD_ID, "bullet"), 0)
        .name("bullet")
        .tracker(64, 1, false)
        .build()

    internal val TARGET_MINECART: EntityEntry = EntityEntryBuilder.create<TargetMinecartEntity>()
        .entity(TargetMinecartEntity::class.java)
        .id(ResourceLocation(TACZLegacy.MOD_ID, "target_minecart"), 1)
        .name("target_minecart")
        .tracker(64, 1, true)
        .build()

    internal fun registerAll(registry: IForgeRegistry<EntityEntry>): Unit {
        registry.register(BULLET)
        registry.register(TARGET_MINECART)
    }
}

internal class EntityKineticBullet : EntityThrowable, IEntityAdditionalSpawnData {
    private data class HitFeedbackResult(
        val appliedDamage: Boolean,
        val baseDamage: Float,
        val headShotMultiplier: Float,
        val headShot: Boolean,
    )

    internal companion object {
        private const val DEFAULT_FORWARD_COMPONENT = 8.0
        private const val DEFAULT_INACCURACY_SCALE = 0.007499999832361937
        private const val FOCUSED_SMOKE_BULLET_SPEED_MULTIPLIER_PROPERTY = "tacz.focusedSmoke.bulletSpeedMultiplier"
        private const val BLOCK_HIT_EFFECT_RANGE = 64.0

        internal fun computeShotDirection(pitch: Double, yaw: Double, spreadX: Double, spreadY: Double): Vec3d {
            val direction = Vector3d(spreadX, spreadY, DEFAULT_FORWARD_COMPONENT)
            direction.rotateX(Math.toRadians(pitch))
            direction.rotateY(Math.toRadians(-yaw))
            val length = direction.length()
            if (length <= 1.0E-8) {
                return Vec3d.ZERO
            }
            return Vec3d(direction.x / length, direction.y / length, direction.z / length)
        }

        private val FOCUSED_SMOKE_HIT_LOG: Boolean = java.lang.Boolean.getBoolean("tacz.focusedSmoke")

        private fun resolveFocusedSmokeBulletSpeedMultiplier(): Double {
            val rawValue = System.getProperty(FOCUSED_SMOKE_BULLET_SPEED_MULTIPLIER_PROPERTY)?.toDoubleOrNull()
                ?: return 1.0
            if (!rawValue.isFinite() || rawValue <= 0.0) {
                return 1.0
            }
            return rawValue
        }
    }

    private var damage: Float = 5.0f
    private var bulletSpeed: Float = 5.0f
    private var bulletGravity: Float = 0.0f
    private var friction: Float = 0.01f
    private var pierce: Int = 1
    /** 已被本子弹结算过伤害的实体（多部件实体按本体记录），保证一发子弹对同一目标只造成一次伤害 */
    private val damagedTargetIds: MutableSet<Int> = HashSet()
    /** 当前正在结算的命中所对应的本体（由 onUpdate 解析后交给 onImpact） */
    private var pendingHitRoot: Entity? = null
    private var lifespan: Int = 200
    private var knockback: Float = 0.0f
    private var igniteEntity: Boolean = false
    private var igniteEntityTime: Int = 2
    private var igniteBlock: Boolean = false
    private var isTracerAmmo: Boolean = false
    private var damageModifier: Float = 1.0f
    private var armorIgnore: Float = 0.0f
    private var headShotMultiplier: Float = 1.0f
    private val damageAdjust: MutableList<DistanceDamagePoint> = mutableListOf()
    /**
     * true 时 [damageAdjust] 是按上游 DamageModifier 算好的最终伤害表（已含开火模式、配件与 DamageBaseMultiplier），
     * 命中时按上游 getDamage 取值；false 时是旧的原始数据（例如没有 [applyGunProperties] 的子弹）。
     */
    private var damageScaled: Boolean = false
    private var startPosX: Double = 0.0
    private var startPosY: Double = 0.0
    private var startPosZ: Double = 0.0
    private var shooterEntityId: Int = -1

    // Explosion properties
    private var hasExplosion: Boolean = false
    private var explosionRadius: Float = 0f
    private var explosionDamage: Float = 0f
    private var explosionKnockback: Boolean = false
    private var explosionDestroyBlock: Boolean = false
    private var explosionDelay: Float = 0f

    /** 发射的枪械 ID，供下游渲染/音效使用 */
    internal var gunId: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "unknown")
        private set
    /** 枪械 display ID，供下游渲染使用 */
    internal var gunDisplayId: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "default")
        private set
    /** 弹药 ID，供下游渲染/特效使用  */
    internal var ammoId: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "empty")
        private set
    /** 客户端：是否已经对本地玩家播放过掠过音效 */
    internal var whizPlayed: Boolean = false
    internal val shooterId: Int
        get() = shooterEntityId
    internal var firstPersonRenderOffset: Vector3f? = null
    internal var firstPersonCameraPitch: Float? = null
    internal var firstPersonCameraYaw: Float? = null

    /** NBT / network deserialization constructor */
    constructor(worldIn: World) : super(worldIn) {
        setSize(0.1f, 0.1f)
    }

    /** 数据驱动构造器：从 BulletCombatData 获取所有弹道参数 */
    constructor(
        worldIn: World,
        shooter: EntityLivingBase,
        bulletData: BulletCombatData,
        gunId: ResourceLocation,
        gunDisplayId: ResourceLocation,
        ammoId: ResourceLocation,
        isTracer: Boolean,
    ) : super(worldIn, shooter) {
        setSize(0.1f, 0.1f)
        this.shooterEntityId = shooter.entityId
        this.damage = bulletData.damage
        this.bulletSpeed = bulletData.speed
        this.bulletGravity = bulletData.gravity
        this.friction = bulletData.friction
        this.pierce = bulletData.pierce
        this.lifespan = bulletData.getLifeTicks()
        this.knockback = bulletData.knockback
        this.igniteEntity = bulletData.igniteEntity
        this.igniteEntityTime = bulletData.igniteEntityTime
        this.igniteBlock = bulletData.igniteBlock
        this.isTracerAmmo = isTracer
        this.gunId = gunId
        this.gunDisplayId = gunDisplayId
        this.ammoId = ammoId
        resetInitialPosition(shooter)
        this.startPosX = posX
        this.startPosY = posY
        this.startPosZ = posZ

        val extraDamage = bulletData.extraDamageData
        this.armorIgnore = ((extraDamage?.armorIgnore ?: 0.0f) * LegacyConfigManager.server.armorIgnoreBaseMultiplier.toFloat())
            .coerceIn(0.0f, 1.0f)
        this.headShotMultiplier = max((extraDamage?.headShotMultiplier ?: 1.0f) * LegacyConfigManager.server.headShotBaseMultiplier.toFloat(), 0.0f)
        this.damageAdjust.clear()
        this.damageAdjust.addAll(extraDamage?.damageAdjust.orEmpty())
        
        val exp = bulletData.explosionData
        if (exp != null && exp.explode) {
            this.hasExplosion = true
            this.explosionRadius = exp.radius
            this.explosionDamage = exp.damage
            this.explosionKnockback = exp.knockback
            this.explosionDestroyBlock = exp.destroyBlock
            this.explosionDelay = if (exp.delay < 0.0f) Float.POSITIVE_INFINITY else exp.delay
        }
    }

    /**
     * 用开火模式与已装配件修正后的数值覆盖子弹参数，与上游 EntityKineticBullet 构造器读取 AttachmentCacheProperty 一致：
     * 伤害表、有效射程、穿甲、爆头、击退、穿透、点燃、爆炸。
     */
    internal fun applyGunProperties(props: com.tacz.legacy.common.resource.GunPropertyCache) {
        this.armorIgnore = props.armorIgnore.coerceIn(0.0f, 1.0f)
        this.headShotMultiplier = max(props.headShotMultiplier, 0.0f)
        this.knockback = max(props.knockback, 0.0f)
        this.pierce = props.pierce.coerceAtLeast(1)
        this.igniteEntity = props.igniteEntity
        this.igniteBlock = props.igniteBlock
        // 上游 getDamage：与第一档距离相同的档位使用（被配件修改过的）有效射程
        val firstDistance = props.damage.firstOrNull()?.distance
        this.damageAdjust.clear()
        props.damage.forEach { point ->
            val distance = if (point.distance == firstDistance) props.effectiveRange else point.distance
            this.damageAdjust += DistanceDamagePoint(distance, point.damage)
        }
        this.damageScaled = true
        val explosion = props.explosion
        if (explosion != null) {
            this.hasExplosion = true
            this.explosionRadius = explosion.radius.coerceAtLeast(0.0f)
            this.explosionDamage = (explosion.damage * LegacyConfigManager.server.damageBaseMultiplier.toFloat()).coerceAtLeast(0.0f)
            this.explosionKnockback = explosion.knockback
            this.explosionDestroyBlock = explosion.destroyBlock
            this.explosionDelay = if (explosion.delay < 0.0f) Float.POSITIVE_INFINITY else explosion.delay
        } else {
            this.hasExplosion = false
        }
    }

    /** 霰弹伤害分摊。与上游 applyShotgunDamageSpread 一致。 */
    internal fun applyShotgunDamageSpread(bulletCount: Int) {
        if (bulletCount > 1) {
            damageModifier = 1.0f / bulletCount
        }
    }

    internal fun shootFromRotation(shooter: Entity, pitch: Float, yaw: Float, velocity: Float, inaccuracy: Float) {
        val spreadX = rand.nextGaussian() * DEFAULT_INACCURACY_SCALE * inaccuracy.toDouble()
        val spreadY = rand.nextGaussian() * DEFAULT_INACCURACY_SCALE * inaccuracy.toDouble()
        shootFromRotation(shooter, pitch, yaw, velocity, spreadX, spreadY)
    }

    internal fun shootFromRotation(shooter: Entity, pitch: Float, yaw: Float, velocity: Float, spreadX: Double, spreadY: Double) {
        val actualVelocity = velocity.toDouble() * resolveFocusedSmokeBulletSpeedMultiplier()
        val direction = computeShotDirection(pitch.toDouble(), yaw.toDouble(), spreadX, spreadY).scale(actualVelocity)
        motionX = direction.x
        motionY = direction.y
        motionZ = direction.z

        val horizontalDistance = sqrt(motionX * motionX + motionZ * motionZ)
        rotationYaw = Math.toDegrees(Math.atan2(motionX, motionZ)).toFloat()
        rotationPitch = Math.toDegrees(Math.atan2(motionY, horizontalDistance)).toFloat()
        prevRotationYaw = rotationYaw
        prevRotationPitch = rotationPitch

        motionX += shooter.motionX
        motionZ += shooter.motionZ
        if (!shooter.onGround) {
            motionY += shooter.motionY
        }
    }

    private fun resetInitialPosition(shooter: EntityLivingBase) {
        val interpolatedX = shooter.lastTickPosX + (shooter.posX - shooter.lastTickPosX) / 2.0
        val interpolatedY = shooter.lastTickPosY + (shooter.posY - shooter.lastTickPosY) / 2.0 + shooter.eyeHeight.toDouble()
        val interpolatedZ = shooter.lastTickPosZ + (shooter.posZ - shooter.lastTickPosZ) / 2.0
        setPosition(interpolatedX, interpolatedY, interpolatedZ)
    }

    /** 获取实际伤害（含霰弹分摊） */
    internal fun getEffectiveDamage(): Float = resolveEffectiveDamageAt(Vec3d(posX, posY, posZ))

    internal fun isTracerAmmo(): Boolean = isTracerAmmo

    internal fun getShooterForRender(): EntityLivingBase? {
        val cached = thrower
        if (cached != null && !cached.isDead) {
            return cached
        }
        if (shooterEntityId < 0) {
            return null
        }
        val resolved = world.getEntityByID(shooterEntityId) as? EntityLivingBase ?: return null
        thrower = resolved
        return resolved
    }

    override fun writeSpawnData(buffer: ByteBuf) {
        buffer.writeFloat(rotationPitch)
        buffer.writeFloat(rotationYaw)
        buffer.writeDouble(motionX)
        buffer.writeDouble(motionY)
        buffer.writeDouble(motionZ)
        ByteBufUtils.writeUTF8String(buffer, gunId.toString())
        ByteBufUtils.writeUTF8String(buffer, gunDisplayId.toString())
        ByteBufUtils.writeUTF8String(buffer, ammoId.toString())
        buffer.writeBoolean(isTracerAmmo)
        buffer.writeInt(shooterEntityId)
        buffer.writeFloat(bulletGravity)
        buffer.writeFloat(friction)
        buffer.writeInt(lifespan)
    }

    override fun readSpawnData(additionalData: ByteBuf) {
        rotationPitch = additionalData.readFloat()
        rotationYaw = additionalData.readFloat()
        prevRotationPitch = rotationPitch
        prevRotationYaw = rotationYaw
        motionX = additionalData.readDouble()
        motionY = additionalData.readDouble()
        motionZ = additionalData.readDouble()
        gunId = ResourceLocation(ByteBufUtils.readUTF8String(additionalData))
        gunDisplayId = ResourceLocation(ByteBufUtils.readUTF8String(additionalData))
        ammoId = ResourceLocation(ByteBufUtils.readUTF8String(additionalData))
        isTracerAmmo = additionalData.readBoolean()
        shooterEntityId = additionalData.readInt()
        bulletGravity = additionalData.readFloat()
        friction = additionalData.readFloat()
        lifespan = additionalData.readInt()
        getShooterForRender()
        if (world.isRemote && java.lang.Boolean.getBoolean("tacz.focusedSmoke")) {
            TACZLegacy.logger.info(
                "[FocusedSmoke] BULLET_CLIENT_SPAWN entityId={} gun={} display={} ammo={} tracer={} shooterId={} shooterResolved={}",
                entityId,
                gunId,
                gunDisplayId,
                ammoId,
                isTracerAmmo,
                shooterEntityId,
                getShooterForRender() != null,
            )
        }
    }

    override fun getGravityVelocity(): Float = bulletGravity

    override fun onImpact(result: RayTraceResult) {
        if (world.isRemote) return

        when (result.typeOfHit) {
            RayTraceResult.Type.ENTITY -> {
                val target = result.entityHit ?: return
                val root = pendingHitRoot ?: MultiPartTargets.rootOf(target)
                val hitPos = result.hitVec ?: Vec3d(target.posX, target.posY + target.height * 0.5, target.posZ)
                // 射手本身（包括射手的部件）不会被自己的子弹命中，也不应消耗穿透次数
                if (target == thrower || root == thrower) return
                // 部件命中不判定爆头：末影龙等实体已由部件自身区分弱点（头部部件全额伤害）
                val headShot = target === root && target is EntityLivingBase && isHeadShot(target, hitPos)
                val feedback = applyDirectHitDamage(target, root, hitPos, headShot)
                if (hasExplosion) {
                    triggerExplosion(hitPos)
                    emitHitFeedback(root, feedback)
                    setDead()
                    return
                }
                emitHitFeedback(root, feedback)
                pierce--
                if (pierce <= 0) setDead()
            }
            RayTraceResult.Type.BLOCK -> {
                val hitPos = result.hitVec ?: Vec3d(posX, posY, posZ)
                val blockPos = result.blockPos
                val state = world.getBlockState(blockPos)
                (state.block as? LegacyTargetBlock)?.onBulletHit(world, blockPos, state)
                if (hasExplosion) {
                    triggerExplosion(hitPos)
                    setDead()
                    return
                }
                if (tryBreakFragileBlock(blockPos, state)) {
                    // destroyBlock 已经播放了破碎粒子与音效
                    setDead()
                    return
                }
                TACZNetworkHandler.sendToAllAround(
                    ServerMessageBulletHitBlock(blockPos, result.sideHit, hitPos.x, hitPos.y, hitPos.z),
                    world.provider.dimension,
                    hitPos.x,
                    hitPos.y,
                    hitPos.z,
                    BLOCK_HIT_EFFECT_RANGE,
                )
                if (igniteBlock && thrower != null) {
                    val pos = result.blockPos.offset(result.sideHit)
                    if (world.isAirBlock(pos) && LegacyConfigManager.common.igniteBlock) {
                        world.setBlockState(pos, Blocks.FIRE.defaultState)
                    }
                }
                setDead()
            }
            else -> {}
        }
    }

    /**
     * 玻璃、玻璃板、树叶等易碎方块被子弹直接击碎（受 DestroyGlass 配置控制）。
     * 玩家射手会触发 BreakEvent 以兼容领地保护，非玩家射手遵循 mobGriefing。
     */
    private fun tryBreakFragileBlock(blockPos: BlockPos, state: IBlockState): Boolean {
        if (!LegacyConfigManager.common.destroyGlass) {
            return false
        }
        if (!isFragileBlock(state)) {
            return false
        }
        if (state.getBlockHardness(world, blockPos) < 0.0f) {
            return false
        }
        val shooter = thrower
        if (shooter is EntityPlayerMP) {
            if (!world.isBlockModifiable(shooter, blockPos) || !shooter.capabilities.allowEdit) {
                return false
            }
            if (MinecraftForge.EVENT_BUS.post(BlockEvent.BreakEvent(world, blockPos, state, shooter))) {
                return false
            }
        } else if (!ForgeEventFactory.getMobGriefingEvent(world, shooter)) {
            return false
        }
        return world.destroyBlock(blockPos, false)
    }

    private fun isFragileBlock(state: IBlockState): Boolean {
        val block = state.block
        return block is BlockGlass ||
            block is BlockStainedGlass ||
            (block is BlockPane && state.material == Material.GLASS) ||
            block is BlockLeaves
    }

    override fun writeEntityToNBT(compound: NBTTagCompound) {
        super.writeEntityToNBT(compound)
        compound.setFloat("Damage", damage)
        compound.setFloat("Speed", bulletSpeed)
        compound.setFloat("Gravity", bulletGravity)
        compound.setFloat("Friction", friction)
        compound.setInteger("Pierce", pierce)
        compound.setFloat("Knockback", knockback)
        compound.setBoolean("IgniteEntity", igniteEntity)
        compound.setInteger("IgniteEntityTime", igniteEntityTime)
        compound.setBoolean("IgniteBlock", igniteBlock)
        compound.setBoolean("IsTracer", isTracerAmmo)
        compound.setFloat("ArmorIgnore", armorIgnore)
        compound.setFloat("HeadShotMultiplier", headShotMultiplier)
        compound.setDouble("StartPosX", startPosX)
        compound.setDouble("StartPosY", startPosY)
        compound.setDouble("StartPosZ", startPosZ)
        compound.setInteger("ShooterEntityId", shooterEntityId)
        val damageAdjustList = NBTTagList()
        damageAdjust.forEach { pair ->
            val entry = NBTTagCompound()
            entry.setFloat("Distance", pair.distance)
            entry.setFloat("Damage", pair.damage)
            damageAdjustList.appendTag(entry)
        }
        compound.setTag("DamageAdjust", damageAdjustList)
        compound.setBoolean("DamageScaled", damageScaled)

        compound.setBoolean("HasExplosion", hasExplosion)
        if (hasExplosion) {
            compound.setFloat("ExplosionRadius", explosionRadius)
            compound.setFloat("ExplosionDamage", explosionDamage)
            compound.setBoolean("ExplosionKnockback", explosionKnockback)
            compound.setBoolean("ExplosionDestroyBlock", explosionDestroyBlock)
            compound.setBoolean("ExplosionDelayInfinite", explosionDelay.isInfinite())
            if (!explosionDelay.isInfinite()) {
                compound.setFloat("ExplosionDelay", explosionDelay)
            }
        }
        compound.setString("GunId", gunId.toString())
        compound.setString("GunDisplayId", gunDisplayId.toString())
        compound.setString("AmmoId", ammoId.toString())
        compound.setFloat("DamageModifier", damageModifier)
    }

    private fun triggerExplosion(position: Vec3d = Vec3d(posX, posY, posZ)) {
        LegacyProjectileExplosionHelper.createExplosion(
            owner = thrower,
            exploder = this,
            x = position.x,
            y = position.y,
            z = position.z,
            damage = explosionDamage,
            radius = explosionRadius,
            knockback = explosionKnockback,
            destroyBlock = explosionDestroyBlock,
        )
    }

    override fun readEntityFromNBT(compound: NBTTagCompound) {
        super.readEntityFromNBT(compound)
        damage = compound.getFloat("Damage")
        bulletSpeed = compound.getFloat("Speed")
        bulletGravity = compound.getFloat("Gravity")
        friction = if (compound.hasKey("Friction")) compound.getFloat("Friction") else 0.01f
        pierce = compound.getInteger("Pierce")
        knockback = if (compound.hasKey("Knockback")) compound.getFloat("Knockback") else 0.0f
        igniteEntity = compound.getBoolean("IgniteEntity")
        igniteEntityTime = if (compound.hasKey("IgniteEntityTime")) compound.getInteger("IgniteEntityTime") else 2
        igniteBlock = compound.getBoolean("IgniteBlock")
        isTracerAmmo = compound.getBoolean("IsTracer")
        armorIgnore = if (compound.hasKey("ArmorIgnore")) compound.getFloat("ArmorIgnore") else 0.0f
        headShotMultiplier = if (compound.hasKey("HeadShotMultiplier")) compound.getFloat("HeadShotMultiplier") else 1.0f
        startPosX = if (compound.hasKey("StartPosX")) compound.getDouble("StartPosX") else posX
        startPosY = if (compound.hasKey("StartPosY")) compound.getDouble("StartPosY") else posY
        startPosZ = if (compound.hasKey("StartPosZ")) compound.getDouble("StartPosZ") else posZ
        shooterEntityId = if (compound.hasKey("ShooterEntityId")) compound.getInteger("ShooterEntityId") else -1
        getShooterForRender()
        damageAdjust.clear()
        if (compound.hasKey("DamageAdjust")) {
            val list = compound.getTagList("DamageAdjust", 10)
            for (index in 0 until list.tagCount()) {
                val entry = list.getCompoundTagAt(index)
                damageAdjust += DistanceDamagePoint(
                    distance = entry.getFloat("Distance"),
                    damage = entry.getFloat("Damage"),
                )
            }
        }
        damageScaled = compound.getBoolean("DamageScaled")

        hasExplosion = compound.getBoolean("HasExplosion")
        if (hasExplosion) {
            explosionRadius = compound.getFloat("ExplosionRadius")
            explosionDamage = compound.getFloat("ExplosionDamage")
            explosionKnockback = compound.getBoolean("ExplosionKnockback")
            explosionDestroyBlock = compound.getBoolean("ExplosionDestroyBlock")
            explosionDelay = if (compound.getBoolean("ExplosionDelayInfinite")) {
                Float.POSITIVE_INFINITY
            } else {
                compound.getFloat("ExplosionDelay")
            }
        }
        if (compound.hasKey("GunId")) gunId = ResourceLocation(compound.getString("GunId"))
        if (compound.hasKey("GunDisplayId")) gunDisplayId = ResourceLocation(compound.getString("GunDisplayId"))
        if (compound.hasKey("AmmoId")) ammoId = ResourceLocation(compound.getString("AmmoId"))
        damageModifier = if (compound.hasKey("DamageModifier")) compound.getFloat("DamageModifier") else 1.0f
    }

    /**
     * Override to skip rotation sync from server packets.
     * The server sends byte-compressed (256-step) rotation values every tick,
     * which contaminate [rotationYaw]/[rotationPitch] precision. Our [onUpdate]
     * computes precise rotation from motion locally, so we only accept position.
     */
    @SideOnly(Side.CLIENT)
    override fun setPositionAndRotationDirect(
        x: Double, y: Double, z: Double,
        yaw: Float, pitch: Float,
        posRotationIncrements: Int, teleport: Boolean,
    ) {
        setPosition(x, y, z)
    }

    /**
     * Block velocity sync packets from overwriting client motion vectors.
     * Upstream uses [setShouldReceiveVelocityUpdates(false)] so the client
     * computes position/motion locally from spawn data + physics. In 1.12
     * we set tracker to not send velocity, but override this as extra safety.
     */
    @SideOnly(Side.CLIENT)
    override fun setVelocity(x: Double, y: Double, z: Double) {
        // no-op: client computes motion locally
    }

    override fun onUpdate() {
        // 完全绕过 EntityThrowable.onUpdate() 的碰撞检测、0.99f 拖拽与 0.2 旋转插值。
        // 与上游 TACZ EntityKineticBullet.tick() + onBulletTick() 逻辑对齐。
        lastTickPosX = posX
        lastTickPosY = posY
        lastTickPosZ = posZ
        // Entity.onUpdate() — 只跑计时器和骑乘逻辑
        super.onEntityUpdate()

        // ---- 服务端碰撞检测 (对齐上游 onBulletTick) ----
        if (!world.isRemote) {
            if (hasExplosion && explosionDelay.isFinite()) {
                explosionDelay -= 0.05f
                if (explosionDelay <= 0 && !isDead) {
                    triggerExplosion()
                    setDead()
                    return
                }
            }

            val startVec = Vec3d(posX, posY, posZ)
            var endVec = Vec3d(posX + motionX, posY + motionY, posZ + motionZ)

            // 方块碰撞
            val blockResult = world.rayTraceBlocks(startVec, endVec, false, true, false)
            if (blockResult != null && blockResult.typeOfHit == RayTraceResult.Type.BLOCK) {
                endVec = blockResult.hitVec
            }

            // 实体碰撞
            val entitiesInRange = world.getEntitiesWithinAABBExcludingEntity(
                this,
                entityBoundingBox.expand(motionX, motionY, motionZ).grow(1.0),
            )
            val hitEntities = mutableListOf<Pair<Entity, Vec3d>>()
            val candidates: List<Entity> = entitiesInRange
            for (entity in entitiesInRange) {
                if (!entity.canBeCollidedWith()) continue
                if (entity === thrower && ticksExisted < 5) continue
                val aabb = entity.entityBoundingBox.grow(0.3)
                val intercept = aabb.calculateIntercept(startVec, endVec)
                if (intercept != null) {
                    hitEntities += entity to intercept.hitVec
                }
            }
            // 按距离排序
            hitEntities.sortBy { (_, hitVec) -> startVec.squareDistanceTo(hitVec) }

            // 处理实体命中
            for ((entity, hitVec) in hitEntities) {
                // 多部件实体：同一发子弹只结算最先命中的那个部件；之前 tick 已命中的目标也不再重复结算
                val root = MultiPartTargets.rootOf(entity, candidates)
                if (FOCUSED_SMOKE_HIT_LOG) {
                    TACZLegacy.logger.info("[FocusedSmoke] BULLET_ENTITY_HIT target={} root={} duplicate={} pierce={}",
                        entity.javaClass.simpleName, root.javaClass.simpleName, damagedTargetIds.contains(root.entityId), pierce)
                }
                if (root === thrower || !damagedTargetIds.add(root.entityId)) continue
                val entityHitResult = RayTraceResult(entity, hitVec)
                if (!net.minecraftforge.event.ForgeEventFactory.onProjectileImpact(this, entityHitResult)) {
                    pendingHitRoot = root
                    try {
                        onImpact(entityHitResult)
                    } finally {
                        pendingHitRoot = null
                    }
                }
                if (isDead) return
                if (pierce < 1) {
                    setDead()
                    return
                }
            }

            // 处理方块命中（在实体命中之后，与上游一致）
            if (blockResult != null && blockResult.typeOfHit == RayTraceResult.Type.BLOCK) {
                if (!net.minecraftforge.event.ForgeEventFactory.onProjectileImpact(this, blockResult)) {
                    onImpact(blockResult)
                }
                if (isDead) return
            }
        }

        // ---- 位置与旋转更新 (对齐上游 tick) ----
        posX += motionX
        posY += motionY
        posZ += motionZ

        val horizontalDist = sqrt(motionX * motionX + motionZ * motionZ)
        val targetYaw = (Math.toDegrees(Math.atan2(motionX, motionZ))).toFloat()
        val targetPitch = (Math.toDegrees(Math.atan2(motionY, horizontalDist))).toFloat()
        if (prevRotationPitch == 0.0f && prevRotationYaw == 0.0f) {
            prevRotationYaw = targetYaw
            prevRotationPitch = targetPitch
        }
        rotationYaw = lerpRotation(prevRotationYaw, targetYaw)
        rotationPitch = lerpRotation(prevRotationPitch, targetPitch)
        // Do NOT set prevRotation = rotation here.
        // Entity.onEntityUpdate() sets prev = current at the START of each tick,
        // matching upstream TACZ where super.tick() → Entity.tick() does the same.
        // Setting it here kills render-frame interpolation (prev == current → no lerp).

        setPosition(posX, posY, posZ)

        if (world.isRemote) {
            LegacyBulletClientEffects.tickBulletWhiz(this)
        }

        // ---- 阻力与重力 (只用 TACZ 的参数，不叠加 vanilla 0.99f) ----
        var frictionFactor = friction
        var gravityValue = bulletGravity
        if (isInWater) {
            frictionFactor = 0.4f
            gravityValue *= 0.6f
        }
        motionX *= (1.0 - frictionFactor)
        motionY *= (1.0 - frictionFactor)
        motionZ *= (1.0 - frictionFactor)
        motionY -= gravityValue

        // ---- 寿命检查 ----
        lifespan--
        if (lifespan <= 0) setDead()
    }

    private fun lerpRotation(previous: Float, current: Float): Float {
        var delta = MathHelper.wrapDegrees(current - previous)
        delta = delta.coerceIn(-180.0f, 180.0f)
        return previous + delta * 0.2f
    }

    /**
     * @param target 实际被命中的实体（可能是多部件实体的部件，伤害仍经由部件结算以保留弱点逻辑）
     * @param root 伤害的实际承受者，无敌帧在它身上重置
     */
    private fun applyDirectHitDamage(target: Entity, root: Entity, hitPosition: Vec3d, headShot: Boolean): HitFeedbackResult {
        val totalDamage = resolveEffectiveDamageAt(hitPosition)
        if (totalDamage <= 0.0f) {
            return HitFeedbackResult(false, 0.0f, 1.0f, headShot)
        }
        val headShotDamage = if (headShot) totalDamage * headShotMultiplier else totalDamage
        val damageSplit = splitDamage(headShotDamage)
        if (root is EntityLivingBase) {
            root.hurtResistantTime = 0
        }
        var applied = false
        if (damageSplit.first > 0.0f) {
            applied = target.attackEntityFrom(createBulletDamageSource(ignoreArmor = false, target = target), damageSplit.first) || applied
        }
        if (damageSplit.second > 0.0f) {
            if (root is EntityLivingBase) {
                root.hurtResistantTime = 0
            }
            applied = target.attackEntityFrom(createBulletDamageSource(ignoreArmor = true, target = target), damageSplit.second) || applied
        }
        applyImpactKnockback(root)
        if (igniteEntity && !root.world.isRemote && LegacyConfigManager.common.igniteEntity) {
            root.setFire(igniteEntityTime)
        }
        return HitFeedbackResult(
            appliedDamage = applied,
            baseDamage = totalDamage,
            headShotMultiplier = if (headShot) headShotMultiplier else 1.0f,
            headShot = headShot,
        )
    }

    private fun emitHitFeedback(target: Entity, feedback: HitFeedbackResult) {
        if (world.isRemote) {
            return
        }
        if (!feedback.appliedDamage) {
            return
        }
        val attacker = thrower
        if (target is EntityLivingBase && !target.isEntityAlive) {
            MinecraftForge.EVENT_BUS.post(
                EntityKillByGunEvent(
                    bullet = this,
                    killedEntity = target,
                    attacker = attacker,
                    gunId = gunId,
                    gunDisplayId = gunDisplayId,
                    baseDamage = feedback.baseDamage,
                    isHeadShot = feedback.headShot,
                    headShotMultiplier = feedback.headShotMultiplier,
                    logicalSide = Side.SERVER,
                ),
            )
            TACZNetworkHandler.sendToDimension(
                ServerMessageGunKill(
                    bulletId = entityId,
                    killedEntityId = target.entityId,
                    attackerId = attacker?.entityId ?: -1,
                    gunId = gunId,
                    gunDisplayId = gunDisplayId,
                    baseDamage = feedback.baseDamage,
                    isHeadShot = feedback.headShot,
                    headShotMultiplier = feedback.headShotMultiplier,
                ),
                world.provider.dimension,
            )
            return
        }

        MinecraftForge.EVENT_BUS.post(
            EntityHurtByGunEvent.Post(
                bullet = this,
                hurtEntity = target,
                attacker = attacker,
                gunId = gunId,
                gunDisplayId = gunDisplayId,
                baseAmount = feedback.baseDamage,
                isHeadShot = feedback.headShot,
                headShotMultiplier = feedback.headShotMultiplier,
                logicalSide = Side.SERVER,
            ),
        )
        TACZNetworkHandler.sendToDimension(
            ServerMessageGunHurt(
                bulletId = entityId,
                hurtEntityId = target.entityId,
                attackerId = attacker?.entityId ?: -1,
                gunId = gunId,
                gunDisplayId = gunDisplayId,
                baseAmount = feedback.baseDamage,
                isHeadShot = feedback.headShot,
                headShotMultiplier = feedback.headShotMultiplier,
            ),
            world.provider.dimension,
        )
    }

    private fun createBulletDamageSource(ignoreArmor: Boolean, target: Entity): DamageSource {
        val rawType = "tacz_bullet_${ammoId.namespace}_${ammoId.path}"
        val damageType = rawType.replace(Regex("[^a-zA-Z0-9_]"), "_")

        val damageSource = if (isTeleportDodgeProne(target)) {
            EntityDamageSource(damageType, thrower)
        } else {
            EntityDamageSourceIndirect(damageType, this, thrower)
        }.setProjectile()

        return if (ignoreArmor) damageSource.setDamageBypassesArmor() else damageSource
    }

    private fun isTeleportDodgeProne(target: Entity): Boolean {
        val registryId = EntityList.getKey(target) ?: return false
        val configuredIds = LegacyConfigManager.common.teleportDodgeEntityIds
        return configuredIds.any { it.equals(registryId.toString(), ignoreCase = true) }
    }
    
    private fun applyImpactKnockback(target: Entity) {
        if (knockback <= 0.0f) {
            return
        }
        // 与上游 TACZ 一致：额外击退只作用于 LivingEntity（上游通过 KnockBackModifier 修改 LivingEntity.knockback）。
        // 矿车、船等非生物实体几乎没有阻力，直接叠加速度会被打飞。
        if (target !is EntityLivingBase) {
            return
        }
        val horizontalSpeed = sqrt(motionX * motionX + motionZ * motionZ)
        if (horizontalSpeed <= 1.0E-6) {
            return
        }
        val normX = motionX / horizontalSpeed
        val normZ = motionZ / horizontalSpeed

        val resistance = target.getEntityAttribute(SharedMonsterAttributes.KNOCKBACK_RESISTANCE)?.attributeValue ?: 0.0
        if (resistance >= 1.0) {
            return
        }
        val effectiveKnockback = (knockback * (1.0 - resistance)).toFloat()

        target.addVelocity(normX * effectiveKnockback * 0.6, 0.1, normZ * effectiveKnockback * 0.6)
        target.velocityChanged = true
    }

    private fun resolveEffectiveDamageAt(hitPosition: Vec3d): Float {
        val origin = Vec3d(startPosX, startPosY, startPosZ)
        val travelDistance = origin.distanceTo(hitPosition)
        if (damageScaled) {
            // 上游 getDamage：取第一档距离大于飞行距离的伤害；都不满足（表里没有写最大距离）时为 0
            val point = damageAdjust.firstOrNull { travelDistance < it.distance } ?: return 0.0f
            return (point.damage * damageModifier).coerceAtLeast(0.0f)
        }
        val adjustedDamage = if (damageAdjust.isEmpty()) {
            damage
        } else {
            damageAdjust.firstOrNull { travelDistance < it.distance || it.distance.isInfinite() }?.damage
                ?: damageAdjust.last().damage
        }
        return (adjustedDamage * LegacyConfigManager.server.damageBaseMultiplier.toFloat() * damageModifier)
            .coerceAtLeast(0.0f)
    }

    private fun splitDamage(totalDamage: Float): Pair<Float, Float> {
        val armorPiercingDamage = (totalDamage * armorIgnore.coerceIn(0.0f, 1.0f)).coerceAtLeast(0.0f)
        val normalDamage = (totalDamage - armorPiercingDamage).coerceAtLeast(0.0f)
        return normalDamage to armorPiercingDamage
    }

    private fun isHeadShot(target: EntityLivingBase, hitPosition: Vec3d): Boolean {
        return resolveHeadShotBox(target).contains(hitPosition)
    }

    private fun resolveHeadShotBox(target: EntityLivingBase): AxisAlignedBB {
        val configured = EntityList.getKey(target)?.let(HeadShotAabbConfigRead::getAabb)
        if (configured != null) {
            return configured.offset(target.posX, target.posY, target.posZ).grow(0.01)
        }
        val halfWidth = target.width / 2.0
        return AxisAlignedBB(
            target.posX - halfWidth,
            target.posY + target.eyeHeight - 0.25,
            target.posZ - halfWidth,
            target.posX + halfWidth,
            target.posY + target.eyeHeight + 0.25,
            target.posZ + halfWidth,
        ).grow(0.01)
    }
}

internal class TargetMinecartEntity : EntityMinecartEmpty {
    constructor(worldIn: World) : super(worldIn)

    constructor(worldIn: World, x: Double, y: Double, z: Double) : super(worldIn, x, y, z)

    /**
     * 被子弹击中时只播放受击效果，不累积矿车损坏值，否则靶车会被几发子弹直接打掉。
     * 其他伤害（玩家近战等）保持原版矿车行为。
     */
    override fun attackEntityFrom(source: DamageSource, amount: Float): Boolean {
        if (source.immediateSource !is EntityKineticBullet) {
            return super.attackEntityFrom(source, amount)
        }
        if (world.isRemote || isDead) {
            return true
        }
        if (isEntityInvulnerable(source)) {
            return false
        }
        rollingDirection = -rollingDirection
        rollingAmplitude = 10
        markVelocityChanged()
        world.playSound(null, posX, posY, posZ, LegacySoundEvents.TARGET_BLOCK_HIT, SoundCategory.NEUTRAL, 1.0f, 1.0f)
        return true
    }

    /** 掉落靶车物品而不是原版矿车 */
    override fun killMinecart(source: DamageSource) {
        setDead()
        if (world.gameRules.getBoolean("doEntityDrops")) {
            val stack = ItemStack(LegacyItems.TARGET_MINECART)
            if (hasCustomName()) {
                stack.setStackDisplayName(customNameTag)
            }
            entityDropItem(stack, 0.0f)
        }
    }

    override fun getCartItem(): ItemStack = ItemStack(LegacyItems.TARGET_MINECART)
}
