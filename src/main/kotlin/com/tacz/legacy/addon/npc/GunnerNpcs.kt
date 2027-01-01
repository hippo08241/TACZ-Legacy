package com.tacz.legacy.addon.npc

import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.entity.EntityList
import net.minecraft.entity.EntityLiving
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.EntitySpawnPlacementRegistry
import net.minecraft.entity.EnumCreatureType
import net.minecraft.entity.monster.EntityIronGolem
import net.minecraft.util.math.BlockPos
import net.minecraft.world.World
import net.minecraft.world.WorldServer
import net.minecraft.world.biome.Biome
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.event.entity.EntityJoinWorldEvent
import net.minecraftforge.event.entity.living.LivingAttackEvent
import net.minecraftforge.event.entity.living.LivingHurtEvent
import net.minecraftforge.event.terraingen.PopulateChunkEvent
import net.minecraftforge.event.world.WorldEvent
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import net.minecraftforge.fml.common.registry.EntityEntry
import net.minecraftforge.fml.common.registry.EntityEntryBuilder

/** 附加内容“NPC”的入口：实体注册、生成和伤害设置 */
internal object GunnerNpcs {
    val ENTRY: EntityEntry = EntityEntryBuilder.create<EntityGunnerNpc>()
        .entity(EntityGunnerNpc::class.java)
        .id(EntityGunnerNpc.ID, 2)
        .name("${EntityGunnerNpc.ID.namespace}.npc")
        .tracker(80, 3, true)
        .build()

    val enabled: Boolean
        get() = LegacyConfigManager.addons.npc.enabled

    fun init() {
        EntitySpawnPlacementRegistry.setPlacementType(EntityGunnerNpc::class.java, EntityLiving.SpawnPlacementType.ON_GROUND)
        MinecraftForge.EVENT_BUS.register(this)
    }

    fun spawn(world: World, x: Double, y: Double, z: Double, yaw: Float, loadout: String): EntityGunnerNpc {
        val npc = EntityGunnerNpc(world)
        npc.setLocationAndAngles(x, y, z, yaw, 0f)
        npc.rotationYawHead = yaw
        npc.equip(loadout)
        world.spawnEntity(npc)
        return npc
    }

    /** 正在生成地形的层数（服务器线程）。1.12 没有“由结构生成”这种生成原因，所以看是不是在生成区块的过程中 */
    private var populating: Int = 0

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun onPopulateStart(@Suppress("UNUSED_PARAMETER") event: PopulateChunkEvent.Pre) {
        populating++
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun onPopulateEnd(@Suppress("UNUSED_PARAMETER") event: PopulateChunkEvent.Post) {
        populating = (populating - 1).coerceAtLeast(0)
    }

    /** 生成地形时出错会少一次 Post */
    @SubscribeEvent
    fun onServerTick(event: TickEvent.ServerTickEvent) {
        if (event.phase == TickEvent.Phase.END) populating = 0
    }

    /**
     * 把结构里新生成的一部分生物换成 NPC（上游 StructureSpawnHandler）。
     * 从存档读出的生物在加入世界之前就已经在区块里（addedToChunk），不处理。
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    fun onEntityJoinWorld(event: EntityJoinWorldEvent) {
        val world = event.world as? WorldServer ?: return
        val entity = event.entity as? EntityLiving ?: return
        val config = LegacyConfigManager.addons.npc
        if (!config.enabled || !config.replaceInStructures || entity.addedToChunk || entity is EntityGunnerNpc) return
        // 铁傀儡由村庄定期生成，不是随地形生成的；玩家搭的不算
        val villageGolem = entity is EntityIronGolem && !entity.isPlayerCreated && world.villageCollection.getNearestVillage(BlockPos(entity), 0) != null
        if (populating == 0 && !villageGolem) return
        val id = EntityList.getKey(entity) ?: return
        for (replacement in NpcData.replacements) {
            if (id !in replacement.entities || entity.rng.nextFloat() >= replacement.chance * config.structureChanceMultiplier) continue
            val inside = if (villageGolem) replacement.structure == VILLAGE else world.chunkProvider.isInsideStructure(world, replacement.structure, BlockPos(entity))
            if (!inside) continue
            val npc = spawn(world, entity.posX, entity.posY, entity.posZ, entity.rotationYaw, replacement.loadout)
            if (!villageGolem) {
                // 只在生成结构时出现一次，所以和原来的居民一样不会自己消失
                npc.enablePersistence()
            }
            event.isCanceled = true
            return
        }
    }

    /** 游戏会用 contains 检查选中的项目是不是还在列表里，所以每次都要放同一个对象 */
    private val naturalSpawn = Biome.SpawnListEntry(EntityGunnerNpc::class.java, 0, 1, 3)

    @SubscribeEvent
    fun onPotentialSpawns(event: WorldEvent.PotentialSpawns) {
        val config = LegacyConfigManager.addons.npc
        if (config.enabled && config.naturalSpawnWeight > 0 && event.type == EnumCreatureType.MONSTER && event.world.provider.isSurfaceWorld) {
            naturalSpawn.itemWeight = config.naturalSpawnWeight
            event.list.add(naturalSpawn)
        }
    }

    @SubscribeEvent
    fun onAttack(event: LivingAttackEvent) {
        val npc = event.source.trueSource as? EntityGunnerNpc ?: return
        if (!LegacyConfigManager.addons.npc.friendlyFire && npc.isAlliedWith(event.entityLiving as EntityLivingBase)) {
            event.isCanceled = true
        }
    }

    @SubscribeEvent
    fun onHurt(event: LivingHurtEvent) {
        if (event.source.trueSource is EntityGunnerNpc) {
            event.amount *= LegacyConfigManager.addons.npc.damageMultiplier.toFloat()
        }
    }

    private const val VILLAGE: String = "Village"
}
