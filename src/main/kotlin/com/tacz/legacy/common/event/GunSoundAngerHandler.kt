package com.tacz.legacy.common.event

import com.tacz.legacy.api.event.GunFireEvent
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.foundation.FocusedSmokeRuntime
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.TACZGunSoundRouting
import net.minecraft.entity.EntityLiving
import net.minecraft.entity.monster.EntityEnderman
import net.minecraft.entity.monster.EntityIronGolem
import net.minecraft.entity.monster.EntityPigZombie
import net.minecraft.entity.monster.EntityPolarBear
import net.minecraft.entity.monster.IMob
import net.minecraft.entity.passive.EntityTameable
import net.minecraft.entity.passive.EntityWolf
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraftforge.common.util.FakePlayer
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 총소리로 주변 몹을 자극한다(원작 1.2.0 GunSoundAngerEvent).
 * 서바이벌 플레이어가 소음기 없이 쏘면, 적대 몹은 그 플레이어를 목표로 삼고 중립 몹은 화가 난다.
 * 거리는 설정값 × 총의 fire_multiplier, 최대 [MAX_ANGER_DISTANCE]칸.
 * 이미 목표가 있거나 같은 팀이거나 플레이어를 공격할 수 없는 몹, 길들인 동물, 플레이어가 만든 철 골렘은 제외.
 */
internal object GunSoundAngerHandler {
    internal const val MAX_ANGER_DISTANCE: Int = 64

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun onGunFire(event: GunFireEvent) {
        if (event.isCanceled || !LegacyConfigManager.common.enableGunSoundAnger || event.logicalSide != Side.SERVER) {
            return
        }
        val player = event.shooter as? EntityPlayerMP ?: return
        if (player is FakePlayer || player.isCreative || player.isSpectator) {
            return
        }
        val stack = event.gunItemStack
        val gun = stack.item as? IGun ?: return
        val gunData = GunDataAccessor.getGunData(gun.getGunId(stack)) ?: return
        if (TACZGunSoundRouting.hasSilencer(stack)) {
            return
        }
        val neutralRadius = cappedRadius(LegacyConfigManager.common.defaultGunSoundNeutralMobAngerDistance, gunData.fireSoundMultiplier)
        val hostileRadius = cappedRadius(LegacyConfigManager.common.defaultGunSoundHostileMobAngerDistance, gunData.fireSoundMultiplier)
        if (neutralRadius <= 0 && hostileRadius <= 0) {
            return
        }
        angerMobs(player, neutralRadius, hostileRadius)
    }

    internal fun cappedRadius(baseRadius: Int, multiplier: Float): Int =
        min((baseRadius * multiplier).roundToInt(), MAX_ANGER_DISTANCE)

    private fun angerMobs(player: EntityPlayerMP, neutralRadius: Int, hostileRadius: Int) {
        val searchRadius = max(neutralRadius, hostileRadius).toDouble()
        val neutralRadiusSq = neutralRadius.toDouble() * neutralRadius
        val hostileRadiusSq = hostileRadius.toDouble() * hostileRadius
        val mobs = player.world.getEntitiesWithinAABB(EntityLiving::class.java, player.entityBoundingBox.grow(searchRadius)) { mob ->
            mob != null && shouldAnger(player, mob, neutralRadiusSq, hostileRadiusSq)
        }
        var neutral = 0
        for (mob in mobs) {
            if (isNeutral(mob)) {
                // 원작 setLastHurtByMob: 맞은 것처럼 반격 AI가 켜짐(좀비 피그맨은 주변 무리도 부름)
                mob.revengeTarget = player
                neutral++
            } else {
                mob.attackTarget = player
            }
        }
        FocusedSmokeRuntime.markGunSoundAnger(neutral, mobs.size - neutral)
    }

    private fun shouldAnger(player: EntityPlayerMP, mob: EntityLiving, neutralRadiusSq: Double, hostileRadiusSq: Double): Boolean {
        if (!mob.isEntityAlive || mob.attackTarget != null) {
            return false
        }
        if (mob.isOnSameTeam(player) || !mob.canAttackClass(player.javaClass)) {
            return false
        }
        val distanceSq = mob.getDistanceSq(player)
        if (isNeutral(mob)) {
            if (mob is EntityTameable && mob.isTamed) {
                return false
            }
            return !(mob is EntityIronGolem && mob.isPlayerCreated) && distanceSq <= neutralRadiusSq
        }
        return mob is IMob && distanceSq <= hostileRadiusSq
    }

    /** 원작 1.20의 NeutralMob에 해당하는 1.12 몹(늑대, 철 골렘, 엔더맨, 좀비 피그맨, 북극곰). */
    internal fun isNeutral(mob: EntityLiving): Boolean =
        mob is EntityWolf || mob is EntityIronGolem || mob is EntityEnderman || mob is EntityPigZombie || mob is EntityPolarBear
}
