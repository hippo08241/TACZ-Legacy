package com.tacz.legacy.addon.tweaks.bullet

import com.google.gson.JsonParseException
import com.tacz.legacy.common.entity.EntityKineticBullet
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.Entity
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.network.play.server.SPacketCustomSound
import net.minecraft.util.EnumParticleTypes
import net.minecraft.util.SoundCategory
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Vec3d
import net.minecraft.world.WorldServer

/** 按规则播放子弹的粒子与声音 */
internal object BulletEffectPlayer {
    private class Emitter(val world: WorldServer, val effect: ParticleEffect, val particle: ParticleEffect.Resolved, val at: Vec3d, val delta: Vec3d) {
        var remaining: Int = effect.duration
    }

    private val emitters = ArrayList<Emitter>()

    fun onBlock(outcome: HitOutcome, world: WorldServer, bullet: EntityKineticBullet, at: Vec3d, pos: BlockPos, state: IBlockState) {
        val shot = lazy(LazyThreadSafetyMode.NONE) { bullet.shotAt(at) }
        BulletRules.find(BulletRules.blockParticles, shot::value, { bulletParticles }) { rule -> rule.blocks.anyOrEmpty { it.test(world, pos, state) } }
            ?.of(outcome)?.filter { effect -> applies(effect, shot.value) && effect.blocks.anyOrEmpty { it.test(world, pos, state) } }
            ?.forEach { emit(world, bullet, at, it, state) }
        BulletRules.find(BulletRules.blockSounds, shot::value, { bulletSounds }) { rule -> rule.blocks.anyOrEmpty { it.test(world, pos, state) } }
            ?.of(outcome)?.filter { effect -> applies(effect, shot.value) && effect.blocks.anyOrEmpty { it.test(world, pos, state) } }
            ?.forEach { play(world, at, it) }
    }

    fun onEntity(outcome: HitOutcome, world: WorldServer, bullet: EntityKineticBullet, at: Vec3d, target: Entity) {
        val shot = lazy(LazyThreadSafetyMode.NONE) { bullet.shotAt(at) }
        BulletRules.find(BulletRules.entityParticles, shot::value, { bulletParticles }) { rule -> rule.entities.anyOrEmpty { it.test(target) } }
            ?.of(outcome)?.filter { effect -> applies(effect, shot.value) && effect.entities.anyOrEmpty { it.test(target) } }
            ?.forEach { emit(world, bullet, at, it, null) }
        BulletRules.find(BulletRules.entitySounds, shot::value, { bulletSounds }) { rule -> rule.entities.anyOrEmpty { it.test(target) } }
            ?.of(outcome)?.filter { effect -> applies(effect, shot.value) && effect.entities.anyOrEmpty { it.test(target) } }
            ?.forEach { play(world, at, it) }
    }

    /** 每 tick 处理完命中之后：飞行声，以及从玩家身边掠过的声音。[start] 为本 tick 的起点 */
    fun onFlight(world: WorldServer, bullet: EntityKineticBullet, state: BulletRuleState, start: Vec3d) {
        val here = lazy(LazyThreadSafetyMode.NONE) { bullet.shotAt(start) }
        BulletRules.find(BulletRules.constantSounds, here::value, { bulletSounds }) { true }
            ?.takeIf { bullet.ticksExisted % it.interval == 0 }
            ?.sounds?.filter { applies(it, here.value) }?.forEach { play(world, start, it) }
        if (BulletRules.whizzSounds.isEmpty()) {
            return
        }
        val path = state.position.subtract(start)
        val length = path.lengthSquared()
        if (length < 1.0e-6) {
            return
        }
        for (player in world.playerEntities) {
            if (player !is EntityPlayerMP || player === bullet.thrower || player in state.hitPlayers) continue
            val eye = player.getPositionEyes(1f)
            // 只在子弹真正经过玩家的那一 tick 播放
            val progress = eye.subtract(start).dotProduct(path) / length
            if (progress !in 0.0..1.0) continue
            val nearest = start.add(path.scale(progress))
            val shot = lazy(LazyThreadSafetyMode.NONE) { bullet.shotAt(state.position) }
            BulletRules.find(BulletRules.whizzSounds, shot::value, { bulletSounds }) { true }
                ?.at(eye.distanceTo(nearest))?.filter { applies(it, shot.value) }?.forEach { send(player, nearest, it) }
        }
    }

    private fun applies(effect: ConditionalEffect, shot: Shot): Boolean = effect.targets.anyOrEmpty { it.test(shot) }

    private fun emit(world: WorldServer, bullet: EntityKineticBullet, at: Vec3d, effect: ParticleEffect, hit: IBlockState?) {
        val particle = try {
            effect.resolve(hit)
        } catch (_: JsonParseException) {
            return
        }
        val forward = Vec3d(bullet.motionX, bullet.motionY, bullet.motionZ)
        emitters += Emitter(world, effect, particle, effect.position.position(at, forward), effect.delta.delta(forward))
    }

    fun tick(world: WorldServer) {
        if (emitters.isEmpty()) {
            return
        }
        val iterator = emitters.iterator()
        while (iterator.hasNext()) {
            val emitter = iterator.next()
            if (emitter.world !== world) continue
            spawn(emitter)
            if (--emitter.remaining <= 0) iterator.remove()
        }
    }

    private fun spawn(emitter: Emitter) {
        val effect = emitter.effect
        val at = emitter.at
        val color = emitter.particle.color
        if (color == null) {
            emitter.world.spawnParticle(
                emitter.particle.type, effect.force, at.x, at.y, at.z, effect.count,
                emitter.delta.x, emitter.delta.y, emitter.delta.z, effect.speed, *emitter.particle.args,
            )
            return
        }
        // 红石粒子的颜色写在偏移里，数量必须是 0；红色为 0 时客户端会换成默认的红色
        repeat(effect.count) {
            val random = emitter.world.rand
            emitter.world.spawnParticle(
                EnumParticleTypes.REDSTONE, effect.force,
                at.x + random.nextGaussian() * emitter.delta.x, at.y + random.nextGaussian() * emitter.delta.y, at.z + random.nextGaussian() * emitter.delta.z,
                0, color.x.coerceAtLeast(1.0e-3), color.y, color.z, 1.0,
            )
        }
    }

    fun forget(world: WorldServer) {
        emitters.removeIf { it.world === world }
    }

    private fun play(world: WorldServer, at: Vec3d, sound: SoundEffect) {
        for (player in world.playerEntities) {
            if (player is EntityPlayerMP && player.getDistanceSq(at.x, at.y, at.z) < sound.reach * sound.reach) {
                send(player, at, sound)
            }
        }
    }

    private fun send(player: EntityPlayerMP, at: Vec3d, sound: SoundEffect): Unit =
        player.connection.sendPacket(SPacketCustomSound(sound.sound.toString(), SoundCategory.NEUTRAL, at.x, at.y, at.z, sound.volume, sound.pitch))
}
