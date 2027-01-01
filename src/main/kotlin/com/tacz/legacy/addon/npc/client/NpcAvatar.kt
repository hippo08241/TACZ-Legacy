package com.tacz.legacy.addon.npc.client

import com.mojang.authlib.GameProfile
import com.tacz.legacy.addon.npc.EntityGunnerNpc
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.client.animation.third.player.AnimatedPlayer
import net.minecraft.client.entity.EntityOtherPlayerMP
import net.minecraft.client.network.NetworkPlayerInfo
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EnumPlayerModelParts
import net.minecraft.util.ResourceLocation
import net.minecraft.world.World
import net.minecraftforge.event.entity.living.LivingEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/**
 * 画 NPC 用的玩家替身（移植自上游 FakePlayer，MIT，Copyright (c) 2024 Corrinedev）。
 *
 * 第三人称持枪动作、盔甲和枪口火焰都是按玩家实现的，所以把 NPC 的状态复制到一个不在世界里的玩家身上，再用玩家的渲染器画。
 */
internal class NpcAvatar(world: World, private val npc: EntityGunnerNpc) : EntityOtherPlayerMP(world, GameProfile(npc.uniqueID, "npc")) {
    override fun getPlayerInfo(): NetworkPlayerInfo? = null

    override fun getLocationSkin(): ResourceLocation = npc.skin

    override fun getSkinType(): String = if (npc.isSlim) "slim" else "default"

    override fun isWearing(part: EnumPlayerModelParts): Boolean = part != EnumPlayerModelParts.CAPE

    override fun isSpectator(): Boolean = false

    /** 每次渲染之前调用 */
    fun copyState() {
        ticksExisted = npc.ticksExisted
        setPosition(npc.posX, npc.posY, npc.posZ)
        prevPosX = npc.prevPosX
        prevPosY = npc.prevPosY
        prevPosZ = npc.prevPosZ
        lastTickPosX = npc.lastTickPosX
        lastTickPosY = npc.lastTickPosY
        lastTickPosZ = npc.lastTickPosZ
        motionX = npc.motionX
        motionY = npc.motionY
        motionZ = npc.motionZ
        rotationYaw = npc.rotationYaw
        prevRotationYaw = npc.prevRotationYaw
        rotationPitch = npc.rotationPitch
        prevRotationPitch = npc.prevRotationPitch
        rotationYawHead = npc.rotationYawHead
        prevRotationYawHead = npc.prevRotationYawHead
        renderYawOffset = npc.renderYawOffset
        prevRenderYawOffset = npc.prevRenderYawOffset
        limbSwing = npc.limbSwing
        limbSwingAmount = npc.limbSwingAmount
        prevLimbSwingAmount = npc.prevLimbSwingAmount
        swingProgress = npc.swingProgress
        prevSwingProgress = npc.prevSwingProgress
        isSwingInProgress = npc.isSwingInProgress
        swingProgressInt = npc.swingProgressInt
        swingingHand = npc.swingingHand
        hurtTime = npc.hurtTime
        deathTime = npc.deathTime
        onGround = npc.onGround
        isSneaking = npc.isSneaking
        isInvisible = npc.isInvisible
        isGlowing = npc.isGlowing
        setFlag(SPRINTING_FLAG, npc.isSprinting)

        // 直接改背包：setItemStackToSlot 会播放穿戴音效
        inventory.mainInventory[inventory.currentItem] = npc.heldItemMainhand
        inventory.offHandInventory[0] = npc.heldItemOffhand
        npc.armorInventoryList.forEachIndexed { index, stack -> inventory.armorInventory[index] = stack }

        val from = npc.operator.getDataHolder()
        val to = IGunOperator.fromLivingEntity(this).getDataHolder()
        to.aimingProgress = from.aimingProgress
        to.prevAimingProgress = from.prevAimingProgress
        to.isAiming = from.isAiming
    }

    private companion object {
        /** Entity 的同步标志位；setSprinting 还会修改属性，这里只需要外观 */
        const val SPRINTING_FLAG: Int = 3
    }
}

internal object NpcAvatars {
    fun of(npc: EntityGunnerNpc): NpcAvatar =
        (npc.avatar as? NpcAvatar)?.takeIf { it.world === npc.world } ?: NpcAvatar(npc.world, npc).also {
            it.copyState()
            npc.avatar = it
        }

    /** 在第三人称里实际画出来的实体：NPC 是它的替身，其他实体是自己 */
    fun shown(entity: EntityLivingBase): EntityLivingBase = if (entity is EntityGunnerNpc) of(entity) else entity

    /** 玩家的动作由 PlayerTickEvent 推进，替身不在世界里，所以跟着 NPC 推进 */
    @SubscribeEvent
    fun onLivingUpdate(event: LivingEvent.LivingUpdateEvent) {
        val npc = event.entityLiving as? EntityGunnerNpc ?: return
        if (npc.world.isRemote) {
            (npc.avatar as? AnimatedPlayer)?.`tacz$getAnimations`()?.tick()
        }
    }
}
