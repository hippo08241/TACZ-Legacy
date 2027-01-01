package com.tacz.legacy.addon.npc

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.entity.shooter.LivingEntityMelee
import com.tacz.legacy.common.resource.GunDataAccessor
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityCreature
import net.minecraft.entity.EntityLiving
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.EnumCreatureType
import net.minecraft.entity.IEntityLivingData
import net.minecraft.entity.SharedMonsterAttributes
import net.minecraft.entity.ai.EntityAIAttackMelee
import net.minecraft.entity.ai.EntityAIHurtByTarget
import net.minecraft.entity.ai.EntityAINearestAttackableTarget
import net.minecraft.entity.ai.EntityAISwimming
import net.minecraft.entity.ai.EntityAIWanderAvoidWater
import net.minecraft.entity.ai.EntityAIWatchClosest
import net.minecraft.inventory.EntityEquipmentSlot
import net.minecraft.item.ItemArmor
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.network.datasync.DataParameter
import net.minecraft.network.datasync.DataSerializers
import net.minecraft.network.datasync.EntityDataManager
import net.minecraft.pathfinding.PathNavigate
import net.minecraft.pathfinding.PathNodeType
import net.minecraft.util.DamageSource
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.BlockPos
import net.minecraft.world.DifficultyInstance
import net.minecraft.world.EnumDifficulty
import net.minecraft.world.EnumSkyBlock
import net.minecraft.world.World
import net.minecraft.world.WorldServer

/**
 * 附加内容：用枪战斗的 NPC。移植自 TACZ: NPCs 2.1.0 的 AutoGunOperator（MIT，Copyright (c) 2024 Corrinedev）。
 *
 * 开枪、换弹、瞄准与玩家走同一套逻辑：IGunOperator 由 LivingEntityMixin 加到所有生物上，并由 ShooterTickHandler 每 tick 驱动。
 * 装备来自 [NpcLoadout]，弹药无限（LivingEntityAmmoCheck）。
 */
public class EntityGunnerNpc(world: World) : EntityCreature(world) {
    private var loadoutName: String = NpcData.DEFAULT
    private var equipped: Boolean = false
    private var naturallySpawned: Boolean = false
    private var meleeCooldown: Int = 0

    internal val gunGoal: NpcGunGoal = NpcGunGoal(this)

    /** 客户端用来渲染的替身（NpcAvatar），服务端始终为 null */
    internal var avatar: Any? = null

    internal val loadout: NpcLoadout
        get() = NpcData.loadout(loadoutName)

    internal val operator: IGunOperator
        get() = IGunOperator.fromLivingEntity(this)

    /** 关掉附加内容后，已有的 NPC 留在原地但不再战斗 */
    internal val isActive: Boolean
        get() = GunnerNpcs.enabled

    internal val isHoldingGun: Boolean
        get() = heldItemMainhand.item is IGun

    init {
        setSize(0.75f, 1.85f)
        setPathPriority(PathNodeType.WATER, 1f)
        tasks.addTask(0, EntityAISwimming(this))
        tasks.addTask(3, gunGoal)
        tasks.addTask(3, object : EntityAIAttackMelee(this, 1.0, false) {
            override fun shouldExecute(): Boolean = isActive && !isHoldingGun && super.shouldExecute()

            override fun shouldContinueExecuting(): Boolean = isActive && !isHoldingGun && super.shouldContinueExecuting()
        })
        tasks.addTask(6, object : EntityAIWanderAvoidWater(this, 1.0) {
            override fun startExecuting() {
                super.startExecuting()
                isSprinting = true
            }

            override fun resetTask() {
                super.resetTask()
                isSprinting = false
            }
        })
        tasks.addTask(10, EntityAIWatchClosest(this, EntityLiving::class.java, 15f))
        targetTasks.addTask(2, EntityAINearestAttackableTarget(this, EntityLivingBase::class.java, 10, true, false) { it != null && isActive && isOpposedTo(it) })
        targetTasks.addTask(8, object : EntityAIHurtByTarget(this, false) {
            override fun shouldExecute(): Boolean {
                val attacker = revengeTarget
                return isActive && attacker !== this@EntityGunnerNpc && !(attacker != null && isAlliedWith(attacker)) && super.shouldExecute()
            }
        })
        targetTasks.addTask(8, NpcHelpAlliesGoal(this))
    }

    override fun entityInit() {
        super.entityInit()
        dataManager.register(SKIN, NpcLoadout.DEFAULT_SKIN.texture)
        dataManager.register(SLIM, NpcLoadout.DEFAULT_SKIN.slim)
    }

    override fun applyEntityAttributes() {
        super.applyEntityAttributes()
        val config = LegacyConfigManager.addons.npc
        attributeMap.registerAttribute(SharedMonsterAttributes.ATTACK_DAMAGE).baseValue = 1.0
        getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH).baseValue = config.maxHealth
        getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED).baseValue = 0.3
        getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE).baseValue = config.followRange
    }

    override fun createNavigator(world: World): PathNavigate = NpcNavigator(this, world)

    override fun getEyeHeight(): Float = 1.62f

    override fun getMaxFallHeight(): Int = 3

    // ---- 敌我 ----

    internal fun isAlliedWith(other: EntityLivingBase): Boolean = loadout.aligned.any { group ->
        if (other is EntityGunnerNpc) group in other.loadout.aligned else NpcData.isMember(other, group)
    }

    internal fun isOpposedTo(other: EntityLivingBase): Boolean = loadout.opposed.any { group ->
        if (other is EntityGunnerNpc) group in other.loadout.aligned else NpcData.isMember(other, group)
    }

    override fun isOnSameTeam(entity: Entity): Boolean = super.isOnSameTeam(entity) || entity is EntityLivingBase && isAlliedWith(entity)

    // ---- 战斗 ----

    /** 手里的枪有没有近战攻击（刺刀、枪托或枪本身） */
    internal fun hasMelee(): Boolean {
        val gun = heldItemMainhand
        val iGun = gun.item as? IGun ?: return false
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(gun)) ?: return false
        return LivingEntityMelee.resolveSource(iGun, gun, gunData) != null
    }

    override fun onUpdate() {
        super.onUpdate()
        if (world.isRemote || !isEntityAlive) {
            return
        }
        if (!equipped) {
            equip(loadoutName)
        }
        if (isActive && isHoldingGun) {
            // 手动枪机的枪每发之后拉栓；其他枪在 bolt() 里直接返回
            operator.bolt()
            tickMelee()
        }
        if (isActive && ticksExisted % ALERT_INTERVAL == entityId % ALERT_INTERVAL) {
            alertEnemies()
        }
    }

    /** 敌人走到身边时用枪近战，冷却期间继续贴上去 */
    private fun tickMelee() {
        val target = attackTarget ?: return
        val distance = getDistanceSq(target)
        if (meleeCooldown <= 0 && distance > MELEE_RANGE_SQ || !hasMelee()) {
            return
        }
        if (distance <= MELEE_RANGE_SQ) {
            faceEntity(target, 15f, 15f)
        }
        if (meleeCooldown > 0) {
            meleeCooldown--
            moveHelper.setMoveTo(target.posX, target.posY, target.posZ, 1.2)
        } else if (distance <= MELEE_RANGE_SQ && operator.getSynMeleeCoolDown() == 0L && entitySenses.canSee(target)) {
            meleeCooldown = 15 + rng.nextInt(10)
            gunGoal.attackDelay = (meleeCooldown * 1.3).toInt()
            operator.melee()
        }
    }

    /** 附近没有目标的敌对生物会来攻击（上游 AlertEnemiesGoal）：僵尸等原本不认识 NPC */
    private fun alertEnemies() {
        world.getEntitiesWithinAABB(EntityCreature::class.java, entityBoundingBox.grow(24.0, 8.0, 24.0)) { it !== this && it != null && it.attackTarget == null }
            .forEach { mob ->
                // 附近大多是同伴，先做最便宜的检查
                if (!isOpposedTo(mob)) {
                    return@forEach
                }
                val range = mob.getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE)?.attributeValue ?: return@forEach
                if (getDistanceSq(mob) < range * range && mob.entitySenses.canSee(this)) {
                    mob.attackTarget = this
                }
            }
    }

    /** 没有枪时赤手攻击 */
    override fun attackEntityAsMob(target: Entity): Boolean {
        super.attackEntityAsMob(target)
        return target.attackEntityFrom(DamageSource.causeMobDamage(this), getEntityAttribute(SharedMonsterAttributes.ATTACK_DAMAGE).attributeValue.toFloat())
    }

    // ---- 装备 ----

    /** 按 [name] 的设定穿上装备、选好名字和皮肤 */
    internal fun equip(name: String) {
        loadoutName = name
        equipped = true
        val server = world as? WorldServer ?: return
        val template = loadout
        fun wear(slot: EntityEquipmentSlot, stack: ItemStack, dropChance: Float) {
            if (!stack.isEmpty && getItemStackFromSlot(slot).isEmpty) {
                setItemStackToSlot(slot, stack)
                setDropChance(slot, dropChance)
            }
        }
        template.equipment?.let { equipment ->
            NpcItems.fromTable(equipment.table, server, rng).forEach { stack ->
                val slot = getSlotForItemStack(stack)
                wear(slot, stack, equipment.dropChance(slot))
            }
        }
        template.items.forEach { (slot, text) -> wear(slot, NpcItems.resolve(text, server, rng), DEFAULT_ITEM_DROP_CHANCE) }
        if (template.names.isNotEmpty() && !hasCustomName()) {
            customNameTag = template.names[rng.nextInt(template.names.size)]
        }
        val skin = template.skins[rng.nextInt(template.skins.size)]
        dataManager.set(SKIN, skin.texture)
        dataManager.set(SLIM, skin.slim)
    }

    /** 没有写明种类的召唤（/summon tacz:npc）和自然生成 */
    override fun onInitialSpawn(difficulty: DifficultyInstance, livingdata: IEntityLivingData?): IEntityLivingData? {
        if (!equipped) {
            equip(loadoutName)
        }
        return super.onInitialSpawn(difficulty, livingdata)
    }

    override fun canPickUpLoot(): Boolean = isActive && LegacyConfigManager.addons.npc.pickUpItems

    override fun canEquipItem(stack: ItemStack): Boolean = stack.item is IGun || stack.item is ItemArmor

    internal val skin: ResourceLocation
        get() = ResourceLocation(dataManager.get(SKIN))

    internal val isSlim: Boolean
        get() = dataManager.get(SLIM)

    // ---- 生成与存档 ----

    /** 自然生成（NaturalSpawnWeight）和刷怪笼会调用；条件与怪物相同 */
    override fun getCanSpawnHere(): Boolean {
        if (!equipped) {
            loadoutName = LegacyConfigManager.addons.npc.naturalSpawnLoadout
            naturallySpawned = true
        }
        return world.difficulty != EnumDifficulty.PEACEFUL && isDarkEnough() && super.getCanSpawnHere()
    }

    private fun isDarkEnough(): Boolean {
        val pos = BlockPos(posX, entityBoundingBox.minY, posZ)
        return world.getLightFor(EnumSkyBlock.SKY, pos) <= rng.nextInt(32) && world.getLightFromNeighbors(pos) <= rng.nextInt(8)
    }

    /** 自然生成的 NPC 计入怪物数量上限 */
    override fun isCreatureType(type: EnumCreatureType, forSpawnCount: Boolean): Boolean =
        if (forSpawnCount && naturallySpawned) type == EnumCreatureType.MONSTER else super.isCreatureType(type, forSpawnCount)

    override fun writeEntityToNBT(compound: NBTTagCompound) {
        super.writeEntityToNBT(compound)
        compound.setString(LOADOUT_TAG, loadoutName)
        compound.setBoolean(EQUIPPED_TAG, equipped)
        compound.setBoolean(NATURAL_TAG, naturallySpawned)
        compound.setTag(SKIN_TAG, NBTTagCompound().apply {
            setString("texture", dataManager.get(SKIN))
            setBoolean("slim", dataManager.get(SLIM))
        })
    }

    override fun readEntityFromNBT(compound: NBTTagCompound) {
        super.readEntityFromNBT(compound)
        if (compound.hasKey(LOADOUT_TAG)) {
            loadoutName = compound.getString(LOADOUT_TAG)
        }
        naturallySpawned = compound.getBoolean(NATURAL_TAG)
        if (compound.getBoolean(EQUIPPED_TAG)) {
            equipped = true
        } else if (!world.isRemote) {
            // /summon tacz:npc ~ ~ ~ {template:"villagers"}
            equip(loadoutName)
        }
        if (compound.hasKey(SKIN_TAG)) {
            val skin = compound.getCompoundTag(SKIN_TAG)
            dataManager.set(SKIN, skin.getString("texture"))
            dataManager.set(SLIM, skin.getBoolean("slim"))
        }
    }

    internal companion object {
        val ID: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "npc")

        private val SKIN: DataParameter<String> = EntityDataManager.createKey(EntityGunnerNpc::class.java, DataSerializers.STRING)
        private val SLIM: DataParameter<Boolean> = EntityDataManager.createKey(EntityGunnerNpc::class.java, DataSerializers.BOOLEAN)

        /** 与上游的 /summon 用同样的名字 */
        private const val LOADOUT_TAG: String = "template"
        private const val EQUIPPED_TAG: String = "templateInitialized"
        private const val NATURAL_TAG: String = "naturallySpawned"
        private const val SKIN_TAG: String = "skin"

        /** 原版生物装备的掉落几率 */
        private const val DEFAULT_ITEM_DROP_CHANCE: Float = 0.085f
        private const val MELEE_RANGE_SQ: Double = 4.5
        private const val ALERT_INTERVAL: Int = 20
    }
}
