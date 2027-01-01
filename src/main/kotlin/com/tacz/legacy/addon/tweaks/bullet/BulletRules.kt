package com.tacz.legacy.addon.tweaks.bullet

import com.google.gson.JsonObject
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.addon.tweaks.TweaksConfig
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZPackEntryType
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.TextComponentTranslation
import net.minecraft.util.text.TextFormatting
import net.minecraft.world.WorldServer
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.event.world.BlockEvent
import net.minecraftforge.event.world.WorldEvent
import net.minecraftforge.fml.common.FMLCommonHandler
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.PlayerEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import net.minecraftforge.fml.relauncher.Side

/**
 * 枪包里的子弹规则：`data/<命名空间>/` 下的 bullet_interactions、bullet_particles、bullet_sounds、melee_interactions，
 * 格式与 TaCZ Tweaks 2.15.0（GPLv3）相同，1.20.1 的规则包可以直接使用。
 *
 * 枪包重载后第一次用到时解析，只在服务端使用。
 */
internal object BulletRules {
    private class Loaded(val snapshot: TACZRuntimeSnapshot?) {
        val blocks = ArrayList<Pair<ResourceLocation, BlockInteraction>>()
        val entities = ArrayList<Pair<ResourceLocation, EntityInteraction>>()
        val shields = ArrayList<Pair<ResourceLocation, ShieldInteraction>>()
        val melee = ArrayList<Pair<ResourceLocation, MeleeInteraction>>()
        val blockParticles = ArrayList<Pair<ResourceLocation, HitEffects<ParticleEffect>>>()
        val entityParticles = ArrayList<Pair<ResourceLocation, HitEffects<ParticleEffect>>>()
        val blockSounds = ArrayList<Pair<ResourceLocation, HitEffects<SoundEffect>>>()
        val entitySounds = ArrayList<Pair<ResourceLocation, HitEffects<SoundEffect>>>()
        val constantSounds = ArrayList<Pair<ResourceLocation, ConstantSounds>>()
        val whizzSounds = ArrayList<Pair<ResourceLocation, WhizzSounds>>()

        /** 有文件解析失败的目录 */
        val failed = LinkedHashSet<String>()
    }

    private var loaded: Loaded = Loaded(null)

    val blocks: List<Pair<ResourceLocation, BlockInteraction>> get() = current().blocks
    val entities: List<Pair<ResourceLocation, EntityInteraction>> get() = current().entities
    val shields: List<Pair<ResourceLocation, ShieldInteraction>> get() = current().shields
    val melee: List<Pair<ResourceLocation, MeleeInteraction>> get() = current().melee
    val blockParticles: List<Pair<ResourceLocation, HitEffects<ParticleEffect>>> get() = current().blockParticles
    val entityParticles: List<Pair<ResourceLocation, HitEffects<ParticleEffect>>> get() = current().entityParticles
    val blockSounds: List<Pair<ResourceLocation, HitEffects<SoundEffect>>> get() = current().blockSounds
    val entitySounds: List<Pair<ResourceLocation, HitEffects<SoundEffect>>> get() = current().entitySounds
    val constantSounds: List<Pair<ResourceLocation, ConstantSounds>> get() = current().constantSounds
    val whizzSounds: List<Pair<ResourceLocation, WhizzSounds>> get() = current().whizzSounds

    fun init(): Unit = MinecraftForge.EVENT_BUS.register(this)

    fun blockTag(tag: ResourceLocation): List<String> = packTag(TACZPackEntryType.ADDON_BLOCK_TAG, tag)

    fun entityTag(tag: ResourceLocation): List<String> = packTag(TACZPackEntryType.ADDON_ENTITY_TAG, tag)

    private fun packTag(type: TACZPackEntryType, tag: ResourceLocation): List<String> =
        files(loaded.snapshot ?: TACZGunPackRuntimeRegistry.getSnapshot(), type)[tag]?.let(::tagEntries).orEmpty()

    private fun files(snapshot: TACZRuntimeSnapshot, type: TACZPackEntryType): Map<ResourceLocation, JsonObject> = snapshot.addonData[type].orEmpty()

    private fun current(): Loaded {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        if (loaded.snapshot !== snapshot) {
            loaded = Loaded(snapshot)
            load(snapshot, loaded)
        }
        return loaded
    }

    private fun load(snapshot: TACZRuntimeSnapshot, into: Loaded) {
        fun each(type: TACZPackEntryType, directory: String, read: (ResourceLocation, JsonObject) -> Unit) {
            files(snapshot, type).forEach { (id, json) ->
                try {
                    read(id, json)
                } catch (exception: RuntimeException) {
                    TACZLegacy.logger.error("Could not read the bullet rule {} in {}: {}", id, directory, exception.message)
                    into.failed += directory
                }
            }
        }
        each(TACZPackEntryType.ADDON_BULLET_INTERACTION, "bullet_interactions") { id, json ->
            val rule = if (json.has("type")) json else convertOldInteraction(json)
            when (val type = rule.string("type")) {
                "block" -> into.blocks += id to BlockInteraction(rule)
                "entity" -> into.entities += id to EntityInteraction(rule)
                "shield" -> into.shields += id to ShieldInteraction(rule)
                else -> unknown("type", type)
            }
        }
        each(TACZPackEntryType.ADDON_MELEE_INTERACTION, "melee_interactions") { id, json ->
            when (val type = json.string("type")) {
                "block" -> into.melee += id to MeleeInteraction(json)
                else -> unknown("type", type)
            }
        }
        each(TACZPackEntryType.ADDON_BULLET_PARTICLE, "bullet_particles") { id, json ->
            when (val type = json.string("type")) {
                "block" -> into.blockParticles += id to HitEffects(json, ::ParticleEffect, HitOutcome::blockKey)
                "entity" -> into.entityParticles += id to HitEffects(json, ::ParticleEffect, HitOutcome::entityKey)
                else -> unknown("type", type)
            }
        }
        each(TACZPackEntryType.ADDON_BULLET_SOUND, "bullet_sounds") { id, json ->
            when (val type = json.string("type")) {
                "block" -> into.blockSounds += id to HitEffects(json, ::SoundEffect, HitOutcome::blockKey)
                "entity" -> into.entitySounds += id to HitEffects(json, ::SoundEffect, HitOutcome::entityKey)
                "constant" -> into.constantSounds += id to ConstantSounds(json)
                "whizz" -> into.whizzSounds += id to WhizzSounds(json)
                // 需要 Sound Physics Remastered 对空间的计算，它没有 1.12 版本
                "airspace" -> TACZLegacy.logger.warn("The bullet sounds {} are of the type airspace, which is not available on Minecraft 1.12", id)
                else -> unknown("type", type)
            }
        }
        listOf(
            into.blocks, into.entities, into.shields, into.melee, into.blockParticles, into.entityParticles,
            into.blockSounds, into.entitySounds, into.constantSounds, into.whizzSounds,
        ).forEach { rules -> rules.sortWith { a, b -> BulletRule.ORDER.compare(a.second, b.second) } }
    }

    /** 第一个适用的规则；打开调试设置时写进日志 */
    inline fun <T : BulletRule> find(
        rules: List<Pair<ResourceLocation, T>>,
        shot: () -> Shot,
        debug: TweaksConfig.Debug.() -> Boolean,
        accepts: (T) -> Boolean,
    ): T? {
        if (rules.isEmpty()) {
            return null
        }
        val current = shot()
        val found = rules.firstOrNull { (_, rule) -> rule.targets.anyOrEmpty { it.test(current) } && accepts(rule) } ?: return null
        if (Tweaks.config?.let { debug(it.debug) } == true) {
            TACZLegacy.logger.info("Bullet rule {} is used for {} (damage {})", found.first, current.weaponId, current.damage)
        }
        return found.second
    }

    private var whizzKnown: Pair<TACZRuntimeSnapshot, Boolean>? = null

    /**
     * 客户端：服务端有没有掠过声音的规则（声音规则会同步）。有的话不再播放本移植自己的掠过音效。
     * 只看类型，不解析：单人游戏里解析结果属于服务端线程。
     */
    fun hasWhizzRules(): Boolean {
        if (Tweaks.config == null) {
            return false
        }
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        whizzKnown?.let { (known, result) -> if (known === snapshot) return result }
        val result = files(snapshot, TACZPackEntryType.ADDON_BULLET_SOUND).values.any { it.get("type")?.takeIf { type -> type.isJsonPrimitive }?.asString == "whizz" }
        whizzKnown = snapshot to result
        return result
    }

    private fun notify(player: EntityPlayer) {
        for (directory in loaded.failed) {
            player.sendMessage(TextComponentTranslation("message.tacz.addon.tweaks.rules_failed", directory).apply { style.color = TextFormatting.RED })
        }
    }

    @SubscribeEvent
    fun onLogin(event: PlayerEvent.PlayerLoggedInEvent) {
        if (Tweaks.config != null) {
            current()
            notify(event.player)
        }
    }

    @SubscribeEvent
    fun onWorldTick(event: TickEvent.WorldTickEvent) {
        val world = event.world as? WorldServer ?: return
        if (event.side != Side.SERVER || event.phase != TickEvent.Phase.END || Tweaks.config == null) {
            return
        }
        // /tacz reload 之后
        if (loaded.snapshot != null && loaded.snapshot !== TACZGunPackRuntimeRegistry.getSnapshot()) {
            current()
            FMLCommonHandler.instance().minecraftServerInstance?.playerList?.players?.forEach(::notify)
        }
        BlockBreakProgress.tick(world)
        BulletEffectPlayer.tick(world)
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun onBlockBreak(event: BlockEvent.BreakEvent) {
        (event.world as? WorldServer)?.let { BlockBreakProgress.clear(it, event.pos) }
    }

    @SubscribeEvent
    fun onWorldUnload(event: WorldEvent.Unload) {
        (event.world as? WorldServer)?.let { world ->
            BlockBreakProgress.forget(world)
            BulletEffectPlayer.forget(world)
        }
    }
}
