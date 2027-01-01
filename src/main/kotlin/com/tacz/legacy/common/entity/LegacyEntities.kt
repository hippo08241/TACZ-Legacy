package com.tacz.legacy.common.entity

import com.tacz.legacy.addon.tweaks.GunValue
import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.addon.tweaks.bullet.BulletEffectPlayer
import com.tacz.legacy.addon.tweaks.bullet.BulletInteractions
import com.tacz.legacy.addon.tweaks.bullet.BulletRuleState
import com.tacz.legacy.addon.tweaks.bullet.Shot
import com.tacz.legacy.common.advancement.TACZCriteria
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.addon.npc.GunnerNpcs
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.entity.KnockBackModifier
import com.tacz.legacy.api.event.AmmoHitBlockEvent
import com.tacz.legacy.api.event.EntityHurtByGunEvent
import com.tacz.legacy.api.event.GunDamageSourcePart
import com.tacz.legacy.api.event.EntityKillByGunEvent
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.client.particle.LegacyBulletClientEffects
import com.tacz.legacy.common.block.LegacyBlocks
import com.tacz.legacy.common.block.LegacyTargetBlock
import com.tacz.legacy.common.resource.BulletCombatData
import com.tacz.legacy.common.resource.DistanceDamagePoint
import com.tacz.legacy.common.resource.GunPropertyCache
import com.tacz.legacy.common.entity.shooter.GunPropertyScripts
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.registry.LegacySoundEvents
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageBulletHitBlock
import com.tacz.legacy.common.network.message.event.ServerMessageGunHurt
import com.tacz.legacy.common.network.message.event.ServerMessageGunKill
import io.netty.buffer.ByteBuf
import com.tacz.legacy.integration.srparasites.ParasiteAdaptationCompat
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.item.EntityMinecartEmpty
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.item.ItemStack
import net.minecraft.entity.projectile.EntityThrowable
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagList
import net.minecraft.init.Blocks
import net.minecraft.util.DamageSource
import net.minecraft.util.EnumParticleTypes
import net.minecraft.util.ResourceLocation
import net.minecraft.util.SoundCategory
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.ChunkPos
import net.minecraft.util.math.MathHelper
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.math.Vec3d
import net.minecraft.world.World
import net.minecraft.world.WorldServer
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.event.ForgeEventFactory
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
import net.minecraft.util.EnumHand
import net.minecraft.util.text.TextComponentTranslation
import java.util.Locale

internal object LegacyEntities {
    internal val BULLET: EntityEntry = EntityEntryBuilder.create<EntityKineticBullet>()
        .entity(EntityKineticBullet::class.java)
        .id(ResourceLocation(TACZLegacy.MOD_ID, "bullet"), 0)
        .name("bullet")
        // 上游 clientTrackingRange(5 区块) / updateInterval(5) / 不同步速度：客户端按生成数据自己模拟弹道
        .tracker(80, 5, false)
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
        registry.register(GunnerNpcs.ENTRY)
    }
}

internal class EntityKineticBullet : EntityThrowable, IEntityAdditionalSpawnData {
    internal companion object {
        /** 原版 World.updateEntityWithOptionalForce：周围这个范围内的区块都已加载时才更新实体（强制加载的区块为 0） */
        private const val UPDATE_RANGE = 32

        /**
         * 下一 tick 还会不会被世界更新。子弹飞到已加载区域边缘后就不再更新，寿命也不再减少：
         * 会一直停在那里，等玩家靠近时才继续飞并命中目标，所以到边缘就移除。
         */
        internal fun canKeepUpdating(world: World, bullet: Entity): Boolean {
            val x = MathHelper.floor(bullet.posX)
            val z = MathHelper.floor(bullet.posZ)
            val range = if (world.persistentChunks.containsKey(ChunkPos(x shr 4, z shr 4))) 0 else UPDATE_RANGE
            return world.isAreaLoaded(BlockPos(x - range, 0, z - range), BlockPos(x + range, 0, z + range)) ||
                ForgeEventFactory.canEntityUpdate(bullet)
        }

        private const val DEFAULT_FORWARD_COMPONENT = 8.0
        private const val DEFAULT_INACCURACY_SCALE = 0.007499999832361937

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

        /** 上游：delay × 20 取整，负数表示不延迟爆炸，至少 1 tick */
        internal fun delayTicks(delaySeconds: Float): Int {
            if (!delaySeconds.isFinite()) return Int.MAX_VALUE
            val ticks = (delaySeconds * 20).toInt()
            return if (ticks < 0) Int.MAX_VALUE else ticks.coerceAtLeast(1)
        }
    }

    private var damage: Float = 5.0f
    private var bulletSpeed: Float = 5.0f
    private var bulletGravity: Float = 0.0f
    private var friction: Float = 0.01f
    private var pierce: Int = 1
    /** 已被本子弹结算过伤害的实体（多部件实体按整只生物记录，见 [isFirstHit]），保证一发子弹对同一目标只造成一次伤害 */
    private val damagedTargetIds: MutableSet<Int> = HashSet()
    /** 本子弹命中过多部件实体的部件 */
    private var brokeThroughPart: Boolean = false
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

    /** 附加内容“操作调整”的状态；客户端，或没有启用时为 null */
    internal var rules: BulletRuleState? = null
        private set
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
    /** 距离延迟爆炸还剩的 tick 数（上游 explosionDelayCount）；Int.MAX_VALUE 表示不会延迟爆炸 */
    private var explosionDelayTicks: Int = Int.MAX_VALUE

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
        isImmuneToFire = true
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
        isImmuneToFire = true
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
        this.rules = BulletRuleState.create(worldIn)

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
            this.explosionDelayTicks = delayTicks(exp.delay)
        }
    }

    /**
     * 用开火模式与已装配件修正后的数值覆盖子弹参数，与上游 EntityKineticBullet 构造器读取 AttachmentCacheProperty 一致：
     * 伤害表、有效射程、穿甲、爆头、击退、穿透、点燃、爆炸。每一项都先交给枪械脚本的 modify_property 修改。
     */
    internal fun applyGunProperties(props: GunPropertyCache, bulletData: BulletCombatData) {
        this.armorIgnore = modifyProperty(GunPropertyScripts.ARMOR_IGNORE, props.armorIgnore).coerceIn(0.0f, 1.0f)
        this.headShotMultiplier = max(modifyProperty(GunPropertyScripts.HEAD_SHOT, props.headShotMultiplier), 0.0f)
        this.knockback = max(modifyProperty(GunPropertyScripts.KNOCKBACK, props.knockback), 0.0f)
        this.lifespan = BulletCombatData.lifeTicks(modifyProperty(GunPropertyScripts.BULLET_LIFE, bulletData.lifeSecond))
        this.bulletGravity = max(modifyProperty(GunPropertyScripts.BULLET_GRAVITY, Tweaks.eval(GunValue.GRAVITY, bulletData.gravity)), 0.0f)
        this.friction = max(modifyProperty(GunPropertyScripts.BULLET_FRICTION, Tweaks.eval(GunValue.FRICTION, bulletData.friction)), 0.0f)
        this.igniteEntity = modifyProperty(GunPropertyScripts.IGNITE_ENTITY, props.igniteEntity)
        this.igniteEntityTime = modifyProperty(GunPropertyScripts.IGNITE_ENTITY_TIME, bulletData.igniteEntityTime).coerceAtLeast(0)
        this.igniteBlock = modifyProperty(GunPropertyScripts.IGNITE_BLOCK, props.igniteBlock)
        val effectiveRange = modifyProperty(GunPropertyScripts.EFFECTIVE_RANGE, props.effectiveRange)
        this.pierce = modifyProperty(GunPropertyScripts.PIERCE, props.pierce).coerceAtLeast(1)
        // 上游 getDamage：与第一档距离相同的档位使用（被配件修改过的）有效射程
        val firstDistance = props.damage.firstOrNull()?.distance
        this.damageAdjust.clear()
        props.damage.forEach { point ->
            val distance = if (point.distance == firstDistance) effectiveRange else point.distance
            this.damageAdjust += DistanceDamagePoint(distance, point.damage)
        }
        this.damageScaled = true
        val explosion = props.explosionValues
        this.hasExplosion = modifyProperty(GunPropertyScripts.EXPLODE_ENABLED, explosion.explode)
        if (hasExplosion) {
            val damage = modifyProperty(GunPropertyScripts.EXPLOSION_DAMAGE, explosion.damage)
            this.explosionRadius = modifyProperty(GunPropertyScripts.EXPLOSION_RADIUS, explosion.radius).coerceAtLeast(0.0f)
            this.explosionDamage = (damage * LegacyConfigManager.server.damageBaseMultiplier.toFloat()).coerceAtLeast(0.0f)
            this.explosionKnockback = modifyProperty(GunPropertyScripts.EXPLOSION_KNOCKBACK, explosion.knockback)
            this.explosionDelayTicks = delayTicks(modifyProperty(GunPropertyScripts.EXPLOSION_DELAY, explosion.delay))
            this.explosionDestroyBlock = modifyProperty(GunPropertyScripts.EXPLOSION_DESTROYS_BLOCK, explosion.destroyBlock)
        }
    }

    /** 上游 modifyProperty：射手手里还是发射这颗子弹的那种枪时，由枪械脚本修改数值 */
    private fun <T : Any> modifyProperty(id: String, original: T): T {
        val shooter = thrower?.takeIf { !world.isRemote } ?: return original
        val stack = shooter.heldItemMainhand
        if ((stack.item as? IGun)?.getGunId(stack) != gunId) {
            return original
        }
        val dataHolder = IGunOperator.fromLivingEntity(shooter)?.getDataHolder() ?: return original
        return GunPropertyScripts.modify(dataHolder, stack, shooter, id, original)
    }

    /** 霰弹伤害分摊。与上游 applyShotgunDamageSpread 一致。 */
    /** 本次射击的额外伤害倍率（脚本 setShotDamageMultiplier，上游 1.2.0），作用于最终伤害 */
    private var shotDamageMultiplier: Float = 1.0f

    internal fun setShotDamageMultiplier(multiplier: Float) {
        shotDamageMultiplier = max(multiplier, 0.0f)
    }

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
        val direction = computeShotDirection(pitch.toDouble(), yaw.toDouble(), spreadX, spreadY).scale(velocity.toDouble())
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

    // ---- 供附加内容的规则使用（addon.tweaks.bullet） ----

    internal val armorIgnoreValue: Float get() = armorIgnore
    internal val pierceLeft: Int get() = pierce

    /** 用掉一次枪的穿透数，返回剩下的 */
    internal fun consumePierce(): Int = --pierce

    /** 飞到 [position] 时的伤害 */
    internal fun damageAt(position: Vec3d): Float = resolveEffectiveDamageAt(position)

    internal fun shotAt(position: Vec3d): Shot = Shot(this, gunId, damageAt(position))

    internal fun sendBulletHole(hit: RayTraceResult): Unit = sendHitBlockEffect(
        ServerMessageBulletHitBlock(
            hit.blockPos, hit.sideHit, hit.hitVec.x, hit.hitVec.y, hit.hitVec.z,
            ammoId.toString(), gunId.toString(), gunDisplayId.toString(), igniteEntity,
        ),
        hit.hitVec,
    )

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
                // 上游对末影龙等的部件也判定爆头；适用 MultiPartHitOnce 的生物由部件自身区分弱点，不再叠加爆头
                val mayBeHeadShot = if (target === root) target is EntityLivingBase else root is EntityLivingBase && !MultiPartTargets.isHitOnce(root)
                val headShot = mayBeHeadShot && BulletHitRules.isHeadShot(target, hitPos)
                onHitEntity(target, hitPos, headShot)
                // 爆炸弹只结算一个实体（爆炸在 onHitEntity 里触发）
                if (hasExplosion) {
                    setDead()
                    return
                }
                // 启用附加内容的规则时，由 strikeByRules 决定能否穿过
                if (rules == null) {
                    pierce--
                    if (pierce <= 0) setDead()
                }
            }
            RayTraceResult.Type.BLOCK -> {
                val hitPos = result.hitVec ?: Vec3d(posX, posY, posZ)
                val blockPos = result.blockPos
                val state = world.getBlockState(blockPos)
                // 先发事件，其他模组可以取消这次命中（子弹继续飞行），与上游一致
                if (MinecraftForge.EVENT_BUS.post(AmmoHitBlockEvent(world, result, state, this))) {
                    return
                }
                // DestroyGlass：击碎 DestroyBlocks 里的方块（不掉落），子弹仍然停在这里
                val destroyed = tryBreakFragileBlock(blockPos, state)
                hitTarget(state, result, hitPos)
                if (hasExplosion) {
                    triggerExplosion(hitPos)
                    // 爆炸直接结束不留弹孔
                    setDead()
                    return
                }
                // 弹孔与点燃特效；方块已被击碎时客户端也不会显示，干脆不发
                if (!destroyed) {
                    sendBulletHole(result)
                }
                val worldServer = world as? WorldServer
                if (igniteBlock) {
                    worldServer?.spawnParticle(EnumParticleTypes.LAVA, hitPos.x, hitPos.y, hitPos.z, 1, 0.0, 0.0, 0.0, 0.0)
                }
                if (igniteBlock && LegacyConfigManager.common.igniteBlock) {
                    val firePos = blockPos.offset(result.sideHit)
                    if (world.isAirBlock(firePos) && Blocks.FIRE.canPlaceBlockAt(world, firePos)) {
                        world.setBlockState(firePos, Blocks.FIRE.defaultState, 11)
                        worldServer?.spawnParticle(
                            EnumParticleTypes.LAVA,
                            hitPos.x - 1.0 + rand.nextDouble() * 2.0, hitPos.y, hitPos.z - 1.0 + rand.nextDouble() * 2.0,
                            4, 0.0, 0.0, 0.0, 0.0,
                        )
                    }
                }
                setDead()
            }
            else -> {}
        }
    }

    /**
     * DestroyGlass：DestroyBlocks 里、硬度不超过 DestroyBlockHardnessThreshold 的方块被子弹直接击碎（不掉落），与上游一致。
     * 与上游不同的是保留了领地保护检查，见 [BulletBlockRules.mayBreak]。
     */
    private fun tryBreakFragileBlock(blockPos: BlockPos, state: IBlockState): Boolean {
        if (!LegacyConfigManager.common.destroyGlass) {
            return false
        }
        val hardness = state.getBlockHardness(world, blockPos)
        if (hardness < 0.0f || hardness > LegacyConfigManager.common.destroyBlockHardnessThreshold) {
            return false
        }
        if (!BulletBlockRules.canDestroy(state) || !BulletBlockRules.mayBreak(world, blockPos, state, thrower)) {
            return false
        }
        return world.destroyBlock(blockPos, false)
    }

    /** 弹孔效果发给 BulletHitBlockEffectSendDistance 范围内的玩家，射手本人总是能收到（上游 sendBulletHitBlockEffect） */
    private fun sendHitBlockEffect(message: ServerMessageBulletHitBlock, hitPos: Vec3d) {
        val worldServer = world as? WorldServer ?: return
        val maxDistance = LegacyConfigManager.server.bulletHitBlockEffectSendDistance
        val maxDistanceSq = maxDistance.toDouble() * maxDistance.toDouble()
        val owner = thrower
        for (player in worldServer.playerEntities) {
            val playerMP = player as? EntityPlayerMP ?: continue
            if (maxDistance > 0 && playerMP !== owner && playerMP.getDistanceSq(hitPos.x, hitPos.y, hitPos.z) > maxDistanceSq) {
                continue
            }
            TACZNetworkHandler.sendToPlayer(message, playerMP)
        }
    }

    /** 子弹不随区块保存（上游 noSave），存档后重新进入世界时不会有悬在半空的子弹 */
    override fun writeToNBTOptional(compound: NBTTagCompound): Boolean = false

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
            compound.setInteger("ExplosionDelayTicks", explosionDelayTicks)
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
            adaptationName = damageTypeName,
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
            explosionDelayTicks = if (compound.hasKey("ExplosionDelayTicks")) compound.getInteger("ExplosionDelayTicks") else Int.MAX_VALUE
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
            // 延迟爆炸（上游 onBulletTick）：计数归零后的下一 tick 爆炸，爆炸后不再处理命中
            if (hasExplosion) {
                if (explosionDelayTicks > 0) {
                    if (explosionDelayTicks != Int.MAX_VALUE) explosionDelayTicks--
                } else {
                    triggerExplosion()
                    setDead()
                    return
                }
            }

            val startVec = Vec3d(posX, posY, posZ)
            val endVec = Vec3d(posX + motionX, posY + motionY, posZ + motionZ)
            val rules = rules
            if (rules == null) {
                traceHits(startVec, endVec)
            } else {
                traceByRules(rules, startVec, endVec)
                BulletEffectPlayer.onFlight(world as WorldServer, this, rules, startVec)
            }
            if (isDead) return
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
            // 上游 AmmoParticleSpawner：飞行拖尾粒子
            com.tacz.legacy.client.particle.AmmoParticleSpawner.tick(this)
        }

        // ---- 阻力与重力 (只用 TACZ 的参数，不叠加 vanilla 0.99f) ----
        var frictionFactor = friction
        var gravityValue = bulletGravity
        if (isInWater) {
            if (world.isRemote) {
                com.tacz.legacy.client.particle.AmmoParticleSpawner.spawnBubbles(this, posX, posY, posZ, motionX, motionY, motionZ)
            }
            frictionFactor = 0.4f
            gravityValue *= 0.6f
        }
        motionX *= (1.0 - frictionFactor)
        motionY *= (1.0 - frictionFactor)
        motionZ *= (1.0 - frictionFactor)
        motionY -= gravityValue

        // ---- 寿命检查 ----
        lifespan--
        if (lifespan <= 0 || (!world.isRemote && !canKeepUpdating(world, this))) setDead()
    }

    /** 先找到第一个挡住子弹的方块，再按距离结算它之前的实体，最后结算方块 */
    private fun traceHits(startVec: Vec3d, endVec: Vec3d) {
        // 方块碰撞（跳过 PassThroughBlocks，上游 BlockRayTrace）
        val blockResult = BulletBlockRayTrace.rayTraceBlocks(world, startVec, endVec)?.takeIf { it.typeOfHit == RayTraceResult.Type.BLOCK }
        for (hit in entityHits(startVec, blockResult?.hitVec ?: endVec)) {
            if (!isFirstHit(hit)) continue
            strike(hit)
            if (isDead) return
            if (pierce < 1) {
                setDead()
                return
            }
        }
        // 处理方块命中（在实体命中之后，与上游一致）
        if (blockResult != null && !ForgeEventFactory.onProjectileImpact(this, blockResult)) {
            onImpact(blockResult)
        }
    }

    /** 附加内容的规则可以让子弹穿过方块，所以按路径上的顺序逐个结算实体与方块（上游 TaCZ Tweaks 的 BulletRayTracer） */
    private fun traceByRules(state: BulletRuleState, startVec: Vec3d, endVec: Vec3d) {
        val world = world as WorldServer
        val hits = entityHits(startVec, endVec)
        var next = 0
        /** 结算 [limit] 之前的实体；返回子弹是否停在其中一个上 */
        fun strikeUntil(limit: Vec3d): Boolean {
            val distance = startVec.squareDistanceTo(limit)
            while (next < hits.size && startVec.squareDistanceTo(hits[next].position) <= distance) {
                val hit = hits[next++]
                if (!isFirstHit(hit)) continue
                state.position = hit.position
                (hit.root as? EntityPlayerMP)?.let(state.hitPlayers::add)
                val rule = BulletInteractions.entityRule(this, hit.position, hit.entity)
                state.withDamageModifier(rule.damageModifier) { strike(hit) }
                val result = BulletInteractions.afterEntity(this, state, rule, hit.position, killed = !hit.root.isEntityAlive)
                BulletEffectPlayer.onEntity(result.outcome, world, this, hit.position, hit.entity)
                if (!result.pierce) {
                    setDead()
                    return true
                }
            }
            return false
        }
        val stopped = BulletBlockRayTrace.rayTraceBlocks(world, startVec, endVec) { hit, block ->
            if (strikeUntil(hit.hitVec)) {
                return@rayTraceBlocks true
            }
            state.position = hit.hitVec
            if (ForgeEventFactory.onProjectileImpact(this, hit)) {
                return@rayTraceBlocks false
            }
            val result = BulletInteractions.onBlock(world, this, state, hit, block)
            BulletEffectPlayer.onBlock(result.outcome, world, this, hit.hitVec, hit.blockPos, block)
            if (!result.pierce) {
                onImpact(hit)
            }
            isDead
        }
        if (stopped == null && !strikeUntil(endVec)) {
            state.position = endVec
        }
    }

    /** 路径碰到的一个实体。[entity] 可能是多部件实体的部件，[root] 是本体，[creatureId] 相同的算同一只生物 */
    private class EntityHit(val entity: Entity, val root: Entity, val creatureId: Int, val position: Vec3d)

    /** 同一只生物只结算最先命中的那个部件，其余的直接穿过，不消耗穿透数 */
    private fun isFirstHit(hit: EntityHit): Boolean {
        val first = hit.creatureId !in damagedTargetIds && hit.entity.entityId !in damagedTargetIds
        // 一节死掉后连接会断开，所以连同命中的那一节一起记下
        damagedTargetIds += hit.creatureId
        damagedTargetIds += hit.entity.entityId
        return first
    }

    /** 两点之间碰到的实体，由近到远 */
    private fun entityHits(startVec: Vec3d, endVec: Vec3d): List<EntityHit> {
        val candidates: List<Entity> = world.getEntitiesWithinAABBExcludingEntity(
            this,
            entityBoundingBox.expand(motionX, motionY, motionZ).grow(1.0),
        )
        val hits = ArrayList<EntityHit>()
        val owner = thrower
        for (entity in candidates) {
            // 上游 PROJECTILE_TARGETS + EntityUtil：可被选中、非旁观者、仍然活着（倒地动画中的生物不再挡子弹）
            if (!entity.canBeCollidedWith() || (entity is EntityPlayer && entity.isSpectator) || !entity.isEntityAlive) continue
            // 不打自己、自己的坐骑与同乘的乘客
            if (entity === owner || BulletHitRules.isOwnerVehicleOrPassenger(owner, entity)) continue
            if (BulletHitRules.isDamageIgnored(entity) || BulletHitRules.isFriendlyFirePassThrough(owner, entity)) continue
            // 被这发子弹打断的部件会变成新的生物留在原处（寄生虫模组的触手），仍算作已经命中过
            if (brokeThroughPart && entity.entityId > entityId) continue
            // 上游命中箱：实际大小，按位移修正并做延迟补偿（原来四周各放大 0.3）
            val intercept = BulletHitboxHelper.fixedBoundingBox(entity, owner).calculateIntercept(startVec, endVec)
            if (intercept != null) {
                val root = MultiPartTargets.rootOf(entity, candidates)
                if (root !== owner) {
                    hits += EntityHit(entity, root, MultiPartTargets.creatureOf(entity, root).entityId, intercept.hitVec)
                }
            }
        }
        hits.sortBy { startVec.squareDistanceTo(it.position) }
        return hits
    }

    private fun strike(hit: EntityHit) {
        brokeThroughPart = brokeThroughPart || (hit.entity !== hit.root && MultiPartTargets.isHitOnce(hit.root))
        val result = RayTraceResult(hit.entity, hit.position)
        if (ForgeEventFactory.onProjectileImpact(this, result)) {
            return
        }
        pendingHitRoot = hit.root
        try {
            onImpact(result)
        } finally {
            pendingHitRoot = null
        }
    }

    private fun lerpRotation(previous: Float, current: Float): Float {
        var delta = MathHelper.wrapDegrees(current - previous)
        delta = delta.coerceIn(-180.0f, 180.0f)
        return previous + delta * 0.2f
    }

    /**
     * 与上游 EntityKineticBullet.onHitEntity 一致：先发 [EntityHurtByGunEvent.Pre]（可取消/修改），再点燃、
     * 用子弹击退强度替换原版受伤击退并造成伤害，爆炸弹在命中处爆炸，最后对生物发 Post/击杀事件。
     *
     * @param hitEntity 实际被命中的实体（可能是多部件实体的部件，伤害仍经由部件结算以保留弱点逻辑）
     */
    private fun onHitEntity(hitEntity: Entity, hitPos: Vec3d, headShotHit: Boolean) {
        val hitRoot = MultiPartTargets.rootOf(hitEntity)
        if (hitRoot is TargetMinecartEntity) {
            // 打靶只播放效果、显示伤害，不造成伤害
            hitRoot.onBulletHit(this, resolveEffectiveDamageAt(hitPos))
            return
        }
        val toPlayer = hitEntity is EntityPlayer
        val pre = EntityHurtByGunEvent.Pre(
            bullet = this,
            hurtEntity = hitEntity,
            attacker = thrower,
            gunId = gunId,
            gunDisplayId = gunDisplayId,
            baseAmount = resolveEffectiveDamageAt(hitPos).let { if (toPlayer) Tweaks.eval(GunValue.PLAYER_DAMAGE, it) else it },
            normalDamageSource = createBulletDamageSource(ignoreArmor = false, target = hitEntity),
            armorPiercingDamageSource = createBulletDamageSource(ignoreArmor = true, target = hitEntity),
            isHeadShot = headShotHit,
            headShotMultiplier = max(if (toPlayer) Tweaks.eval(GunValue.PLAYER_HEADSHOT, headShotMultiplier) else headShotMultiplier, 0.0f),
            logicalSide = Side.SERVER,
        )
        if (MinecraftForge.EVENT_BUS.post(pre)) {
            return
        }
        val entity = pre.hurtEntity ?: return
        val root = MultiPartTargets.rootOf(entity)
        val attacker = pre.attacker
        val hitGunId = pre.gunId
        val baseDamage = pre.baseAmount
        val headShot = pre.isHeadShot
        val multiplier = pre.headShotMultiplier
        // 点燃（在伤害之前，伤害为 0 也会点燃）
        if (igniteEntity && LegacyConfigManager.common.igniteEntity) {
            entity.setFire(igniteEntityTime)
            (world as? WorldServer)?.spawnParticle(
                EnumParticleTypes.LAVA, entity.posX, entity.posY + entity.eyeHeight, entity.posZ, 1, 0.0, 0.0, 0.0, 0.0,
            )
        }
        val normalSource = pre.getDamageSource(GunDamageSourcePart.NON_ARMOR_PIERCING)
        val piercingSource = pre.getDamageSource(GunDamageSourcePart.ARMOR_PIERCING)
        val damage = (if (headShot) baseDamage * multiplier else baseDamage).let { full ->
            val bulletSources = listOf(normalSource, piercingSource).filterIsInstance<BulletDamageSources.Bullet>()
            // 其他模组换掉了伤害源时不处理盾牌，照原版结算
            if (rules == null || bulletSources.size != 2) full else BulletInteractions.onShield(this, root, full, bulletSources, hitPos)
        }
        val knockbackModifier = root as? KnockBackModifier
        if (root is EntityLivingBase && knockbackModifier != null) {
            // 取消原版受伤击退，换成子弹自身的击退强度（BulletKnockbackHandler）
            knockbackModifier.setKnockBackStrength(knockback.toDouble())
            try {
                attackSplit(entity, root, damage, normalSource, piercingSource)
            } finally {
                knockbackModifier.resetKnockBackStrength()
            }
        } else {
            attackSplit(entity, root, damage, normalSource, piercingSource)
        }
        if (hasExplosion) {
            // 取消无敌时间，让爆炸伤害也能作用在被直接命中的实体上
            root.hurtResistantTime = 0
            triggerExplosion(hitPos)
        }
        if (root !is EntityLivingBase) {
            return
        }
        val attackerId = attacker?.entityId ?: -1
        if (root.health <= 0.0f || root.isDead) {
            MinecraftForge.EVENT_BUS.post(
                EntityKillByGunEvent(
                    bullet = this,
                    killedEntity = root,
                    attacker = attacker,
                    gunId = hitGunId,
                    gunDisplayId = gunDisplayId,
                    baseDamage = baseDamage,
                    isHeadShot = headShot,
                    headShotMultiplier = multiplier,
                    logicalSide = Side.SERVER,
                ),
            )
            TACZNetworkHandler.sendToDimension(
                ServerMessageGunKill(
                    bulletId = entityId,
                    killedEntityId = root.entityId,
                    attackerId = attackerId,
                    gunId = hitGunId,
                    gunDisplayId = gunDisplayId,
                    baseDamage = baseDamage,
                    isHeadShot = headShot,
                    headShotMultiplier = multiplier,
                ),
                world.provider.dimension,
            )
        } else {
            MinecraftForge.EVENT_BUS.post(
                EntityHurtByGunEvent.Post(
                    bullet = this,
                    hurtEntity = root,
                    attacker = attacker,
                    gunId = hitGunId,
                    gunDisplayId = gunDisplayId,
                    baseAmount = baseDamage,
                    isHeadShot = headShot,
                    headShotMultiplier = multiplier,
                    logicalSide = Side.SERVER,
                ),
            )
            TACZNetworkHandler.sendToDimension(
                ServerMessageGunHurt(
                    bulletId = entityId,
                    hurtEntityId = root.entityId,
                    attackerId = attackerId,
                    gunId = hitGunId,
                    gunDisplayId = gunDisplayId,
                    baseAmount = baseDamage,
                    isHeadShot = headShot,
                    headShotMultiplier = multiplier,
                ),
                world.provider.dimension,
            )
        }
    }

    /**
     * 按穿甲比例拆成普通伤害与穿甲伤害两次结算，每次之前清掉本体的无敌时间（上游 tacAttackEntity）。
     * 为 0 的那一部分不结算，避免对同一目标多播一次受伤音效与击退。
     */
    private fun attackSplit(hitPart: Entity, root: Entity, damage: Float, normal: DamageSource, piercing: DamageSource) {
        val armorPercent = armorIgnore.coerceIn(0.0f, 1.0f)
        val normalDamage = damage * (1.0f - armorPercent)
        val piercingDamage = damage * armorPercent
        val name = damageTypeName
        if (normalDamage > 0.0f) {
            root.hurtResistantTime = 0
            ParasiteAdaptationCompat.attack(root, normal, name) { hitPart.attackEntityFrom(normal, normalDamage) }
        }
        if (piercingDamage > 0.0f) {
            root.hurtResistantTime = 0
            ParasiteAdaptationCompat.attack(root, piercing, name) { hitPart.attackEntityFrom(piercing, piercingDamage) }
        }
    }

    /** 这发子弹（包括它的爆炸）的伤害类型名，也是伤害适应的名称 */
    private val damageTypeName: String
        get() = BulletDamageSources.typeFor(ammoId, gunId)

    private fun createBulletDamageSource(ignoreArmor: Boolean, target: Entity): DamageSource =
        BulletDamageSources.create(
            damageTypeName, this, thrower, ignoreArmor,
            directFromOwner = BulletHitRules.ignoresIndirectDamage(target) || BulletHitRules.takesMeleeDamage(target),
            ignoreInvulnerability = BulletHitRules.takesVoidDamage(target),
        )

    /** 命中标靶：标靶倒下，并告诉射手伤害和距离（上游 TargetBlock.onProjectileHit） */
    private fun hitTarget(state: IBlockState, result: RayTraceResult, hitPos: Vec3d) {
        val target = state.block as? LegacyTargetBlock ?: return
        if (!target.onProjectileHit(world, result.blockPos, state, result)) {
            return
        }
        val player = thrower as? EntityPlayer ?: return
        val distance = hitPos.distanceTo(player.positionVector)
        player.sendStatusMessage(
            TextComponentTranslation(
                "message.tacz.target_minecart.hit",
                String.format(Locale.ROOT, "%.1f", resolveEffectiveDamageAt(hitPos)),
                String.format(Locale.ROOT, "%.2f", distance),
            ),
            true,
        )
        TACZCriteria.onTargetHit(player, distance)
    }

    private fun resolveEffectiveDamageAt(hitPosition: Vec3d): Float {
        val origin = Vec3d(startPosX, startPosY, startPosZ)
        val travelDistance = origin.distanceTo(hitPosition)
        if (damageScaled) {
            // 上游 getDamage：取第一档距离大于飞行距离的伤害；都不满足（表里没有写最大距离）时为 0
            val table = damageAdjust.firstOrNull { travelDistance < it.distance }?.damage ?: 0.0f
            val base = rules?.modify(table) ?: table
            val modified = modifyProperty(GunPropertyScripts.DAMAGE, (base * damageModifier).coerceAtLeast(0.0f))
            return (modified * shotDamageMultiplier).coerceAtLeast(0.0f)
        }
        val adjustedDamage = if (damageAdjust.isEmpty()) {
            damage
        } else {
            damageAdjust.firstOrNull { travelDistance < it.distance || it.distance.isInfinite() }?.damage
                ?: damageAdjust.last().damage
        }
        return (adjustedDamage * LegacyConfigManager.server.damageBaseMultiplier.toFloat() * damageModifier * shotDamageMultiplier)
            .coerceAtLeast(0.0f)
    }
}

internal class TargetMinecartEntity : EntityMinecartEmpty {
    constructor(worldIn: World) : super(worldIn)

    constructor(worldIn: World, x: Double, y: Double, z: Double) : super(worldIn, x, y, z)

    init {
        // 标靶立在矿车上，子弹要能打中整个人形
        setSize(0.75f, 2.4f)
    }

    override fun canBeRidden(): Boolean = false

    override fun processInitialInteract(player: EntityPlayer, hand: EnumHand): Boolean = false

    override fun getMaxCartSpeedOnRail(): Float = 0.2f

    /** 只用来让矿车渲染器去画车上的内容，实际画的是 TargetMinecartRenderer 里的模型 */
    override fun getDefaultDisplayTile(): IBlockState = LegacyBlocks.TARGET.defaultState

    @SideOnly(Side.CLIENT)
    override fun isInRangeToRenderDist(distance: Double): Boolean {
        val range = entityBoundingBox.averageEdgeLength.takeUnless(Double::isNaN) ?: 1.0
        val limit = range * LegacyConfigManager.client.targetRenderDistance * getRenderDistanceWeight()
        return distance < limit * limit
    }

    /**
     * 被子弹击中（上游 TargetMinecart.onProjectileHit）：只有玩家射出的子弹有效，播放晃动与受击音效、
     * 通知射手显示伤害，不造成伤害（不累积矿车损坏值，否则靶车几发就被打掉）。
     */
    internal fun onBulletHit(bullet: EntityKineticBullet, damage: Float) {
        if (world.isRemote || isDead) {
            return
        }
        val player = bullet.thrower as? EntityPlayer ?: return
        rollingDirection = -1
        rollingAmplitude = 10
        this.damage = 10.0f
        markVelocityChanged()
        TACZCriteria.onTargetHit(player, positionVector.distanceTo(player.positionVector))
        // 原版声音的传播距离 = 16 × 音量
        val volume = (LegacyConfigManager.common.targetSoundDistance / 16.0f).coerceAtLeast(0.0f)
        world.playSound(null, posX, posY, posZ, LegacySoundEvents.TARGET_BLOCK_HIT, SoundCategory.BLOCKS, volume, rand.nextFloat() * 0.1f + 0.9f)
        MinecraftForge.EVENT_BUS.post(
            EntityHurtByGunEvent.Post(
                bullet = bullet,
                hurtEntity = this,
                attacker = player,
                gunId = bullet.gunId,
                gunDisplayId = bullet.gunDisplayId,
                baseAmount = damage,
                isHeadShot = false,
                headShotMultiplier = 1.0f,
                logicalSide = Side.SERVER,
            ),
        )
        TACZNetworkHandler.sendToDimension(
            ServerMessageGunHurt(
                bulletId = bullet.entityId,
                hurtEntityId = entityId,
                attackerId = player.entityId,
                gunId = bullet.gunId,
                gunDisplayId = bullet.gunDisplayId,
                baseAmount = damage,
                isHeadShot = false,
                headShotMultiplier = 1.0f,
            ),
            world.provider.dimension,
        )
    }

    /** 靶车不受爆炸伤害（上游 isInvulnerableTo IS_EXPLOSION） */
    override fun isEntityInvulnerable(source: DamageSource): Boolean = source.isExplosion || super.isEntityInvulnerable(source)

    /** 掉落靶车物品而不是原版矿车 */
    override fun killMinecart(source: DamageSource) {
        setDead()
        if (world.gameRules.getBoolean("doEntityDrops")) {
            entityDropItem(cartItem, 0.0f)
        }
    }

    override fun getCartItem(): ItemStack = ItemStack(LegacyItems.TARGET_MINECART).also { stack ->
        if (hasCustomName()) {
            stack.setStackDisplayName(customNameTag)
        }
    }
}
