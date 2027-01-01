package com.tacz.legacy.common.entity

import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.common.config.HeadShotAabbConfigRead
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityList
import net.minecraft.entity.monster.EntityEnderman
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.MathHelper
import net.minecraft.util.math.Vec3d
import java.util.LinkedList
import java.util.WeakHashMap

/**
 * 服务端命中箱修正与延迟补偿，与上游 HitboxHelper 一致：
 * 所有实体的命中箱按本 tick 位移扩展并向后偏移 5 个位移量（客户端看到的实体位置落后于服务端）；
 * 玩家射击玩家时按射手延迟取被击者若干 tick 之前的命中箱（ServerHitboxLatencyFix）。
 * 只在服务端主线程使用。
 */
internal object BulletHitboxHelper {
    private val positions = WeakHashMap<EntityPlayer, LinkedList<Vec3d>>()
    private val boxes = WeakHashMap<EntityPlayer, LinkedList<AxisAlignedBB>>()
    private val velocities = WeakHashMap<EntityPlayer, LinkedList<Vec3d>>()

    private fun saveTicks(): Int =
        MathHelper.floor(LegacyConfigManager.common.serverHitboxLatencyMaxSaveMs / 1000.0 * 20.0 + 0.5).coerceAtLeast(1)

    /** 每个服务端玩家 tick 结束时记录位置、命中箱与速度 */
    internal fun onPlayerTick(player: EntityPlayer) {
        if (player.isSpectator) {
            onPlayerLoggedOut(player)
            return
        }
        val playerPositions = positions.getOrPut(player) { LinkedList() }
        val playerBoxes = boxes.getOrPut(player) { LinkedList() }
        val playerVelocities = velocities.getOrPut(player) { LinkedList() }
        playerPositions.addFirst(Vec3d(player.posX, player.posY, player.posZ))
        playerBoxes.addFirst(player.entityBoundingBox)
        playerVelocities.addFirst(playerVelocity(player))
        // 位置只用于计算速度，保留两个即可
        while (playerPositions.size > 2) {
            playerPositions.removeLast()
        }
        val limit = saveTicks()
        while (playerBoxes.size > limit) {
            playerBoxes.removeLast()
            playerVelocities.removeLast()
        }
    }

    internal fun onPlayerLoggedOut(player: EntityPlayer) {
        positions.remove(player)
        boxes.remove(player)
        velocities.remove(player)
    }

    /** 最近一 tick 的位置差（上游 getPlayerVelocity，也用于判断射手是否在移动） */
    internal fun currentVelocity(player: EntityPlayer): Vec3d = playerVelocity(player)

    private fun playerVelocity(player: EntityPlayer): Vec3d {
        val playerPositions = positions[player] ?: return Vec3d.ZERO
        if (playerPositions.size < 2) {
            return Vec3d.ZERO
        }
        return playerPositions.first.subtract(playerPositions.last)
    }

    private fun boundingBox(player: EntityPlayer, ping: Int): AxisAlignedBB {
        val playerBoxes = boxes[player]
        if (playerBoxes.isNullOrEmpty()) {
            return player.entityBoundingBox
        }
        return playerBoxes[ping.coerceIn(0, playerBoxes.size - 1)]
    }

    private fun velocity(player: EntityPlayer, ping: Int): Vec3d {
        val playerVelocities = velocities[player]
        if (playerVelocities.isNullOrEmpty()) {
            return playerVelocity(player)
        }
        return playerVelocities[ping.coerceIn(0, playerVelocities.size - 1)]
    }

    /** 上游 getFixedBoundingBox */
    internal fun fixedBoundingBox(entity: Entity, owner: Entity?): AxisAlignedBB {
        var box = entity.entityBoundingBox
        // Immersive Vehicles 的载具用自己的子类表示由许多方块拼成的外形，expand 和 offset 会把它变成整个外接长方体
        if (box.javaClass !== AxisAlignedBB::class.java && Tweaks.isOn { compat.immersiveVehicles }) {
            return box
        }
        var motion = Vec3d(entity.posX - entity.lastTickPosX, entity.posY - entity.lastTickPosY, entity.posZ - entity.lastTickPosZ)
        // 延迟补偿：只有射手和被击者都是玩家时
        if (LegacyConfigManager.common.serverHitboxLatencyFix && entity is EntityPlayerMP && owner is EntityPlayerMP) {
            val ping = MathHelper.floor(owner.ping / 1000.0 * 20.0 + 0.5)
            box = boundingBox(entity, ping)
            motion = velocity(entity, ping)
        }
        // 站立的玩家命中箱略高一点
        val expandHeight = if (entity is EntityPlayer && !entity.isSneaking) 0.0625 else 0.0
        box = box.expand(0.0, expandHeight, 0.0)
        // 按速度扩展命中箱
        box = box.expand(motion.x, motion.y, motion.z)
        if (entity is EntityPlayerMP) {
            val offset = LegacyConfigManager.common.serverHitboxOffset
            if (entity.isRiding) {
                box = box.offset(motion.scale(offset / 2))
            }
            box = box.offset(motion.scale(offset))
        }
        // 对所有实体统一应用的偏移（上游实验得出的定值）
        if (entity.isRiding || entity is TargetMinecartEntity) {
            box = box.offset(motion.scale(-2.5))
        }
        return box.offset(motion.scale(-5.0))
    }
}

/** 子弹能否命中某个实体，与上游 EntityUtil 一致。 */
internal object BulletHitRules {
    /** 上游 isBulletDamageIgnored：多部件实体按本体判断 */
    internal fun isDamageIgnored(entity: Entity?): Boolean {
        if (entity == null || !LegacyConfigManager.common.enableBulletDamageIgnoreList) {
            return false
        }
        return isListed(entity, LegacyConfigManager.common.bulletDamageIgnoreList)
    }

    /** IgnoreTeamFriendlyFire：同队且关闭了友伤时子弹直接穿过，不消耗穿透数 */
    internal fun isFriendlyFirePassThrough(owner: Entity?, target: Entity): Boolean {
        if (!LegacyConfigManager.common.ignoreTeamFriendlyFire || owner == null) {
            return false
        }
        val team = owner.team ?: return false
        return team.isSameTeam(target.team) && !team.allowFriendlyFire
    }

    /**
     * 会无视投射物（间接伤害）攻击的实体：子弹改用射手作为直接来源，让它们照常受到子弹伤害
     * （上游用 tacz:use_magic_damage_on 标签改成魔法伤害；1.12 的末影人连间接魔法伤害也会无视）。
     * 原版末影人及其子类自动适用，其他模组实体写在 TeleportDodgeEntityIds 里。多部件实体按本体判断。
     * 附加内容可以让末影人照原版躲开子弹。
     */
    internal fun ignoresIndirectDamage(entity: Entity): Boolean =
        if (MultiPartTargets.rootOf(entity) is EntityEnderman) {
            !Tweaks.isOn { endermenEvadeBullets }
        } else {
            isListed(entity, LegacyConfigManager.compat.teleportDodgeEntityIds)
        }

    /** 上游 tacz:pretend_melee_damage_on 标签：子弹算作射手直接攻击 */
    internal fun takesMeleeDamage(entity: Entity): Boolean = isListed(entity, LegacyConfigManager.compat.pretendMeleeDamageEntityIds)

    /** 上游 tacz:use_void_damage_on 标签：子弹无视无敌状态 */
    internal fun takesVoidDamage(entity: Entity): Boolean = isListed(entity, LegacyConfigManager.compat.voidDamageEntityIds)

    private fun isListed(entity: Entity, ids: List<String>): Boolean {
        if (ids.isEmpty()) {
            return false
        }
        val id = EntityList.getKey(MultiPartTargets.rootOf(entity)) ?: return false
        return ids.any { it.equals(id.toString(), ignoreCase = true) }
    }

    /** 射手自己的坐骑以及同乘一辆载具的其他乘客 */
    internal fun isOwnerVehicleOrPassenger(owner: Entity?, target: Entity): Boolean =
        owner != null && target.isRidingSameEntity(owner)

    /**
     * 上游爆头判定：命中点相对实体脚下的位置在配置的头部范围内；
     * 没有配置时，高度在眼睛 ±0.25 之间即为爆头（不限水平位置）。多部件实体的部件按部件自己的位置与高度判定，配置取本体的。
     */
    internal fun isHeadShot(entity: Entity, hitPos: Vec3d): Boolean {
        val relative = hitPos.subtract(entity.posX, entity.posY, entity.posZ)
        val configured = EntityList.getKey(MultiPartTargets.rootOf(entity))?.let(HeadShotAabbConfigRead::getAabb)
        if (configured != null) {
            return configured.contains(relative)
        }
        val eyeHeight = entity.eyeHeight.toDouble()
        return relative.y > eyeHeight - 0.25 && relative.y < eyeHeight + 0.25
    }
}
