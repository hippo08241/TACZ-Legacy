package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.block.entity.AmmoStorageTileEntity
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.GunDataAccessor
import io.netty.buffer.ByteBuf
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.init.SoundEvents
import net.minecraft.item.ItemStack
import net.minecraft.util.SoundCategory
import net.minecraft.util.math.BlockPos
import net.minecraft.util.text.TextComponentTranslation
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * C2S：持枪对着弹药储存箱按交互键，取出一组当前枪械使用的弹药（上游 ClientMessageAmmoStorageInteract）。
 * 5 tick 冷却；1 秒内连续取同一种弹药时，提示里累计显示总数。
 */
public class ClientMessageAmmoStorageInteract() : IMessage, IMessageHandler<ClientMessageAmmoStorageInteract, IMessage?> {
    private var pos: BlockPos = BlockPos.ORIGIN

    public constructor(pos: BlockPos) : this() {
        this.pos = pos
    }

    override fun fromBytes(buf: ByteBuf) {
        pos = BlockPos.fromLong(buf.readLong())
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeLong(pos.toLong())
    }

    override fun onMessage(message: ClientMessageAmmoStorageInteract, ctx: MessageContext): IMessage? {
        val player = ctx.serverHandler.player
        player.serverWorld.addScheduledTask { handle(player, message.pos) }
        return null
    }

    internal fun handle(player: EntityPlayerMP, pos: BlockPos) {
        if (player.isSpectator) {
            return
        }
        val data = player.entityData
        val gameTime = player.world.totalWorldTime
        val lastPickup = data.getLong(LAST_PICKUP_TAG)
        if (lastPickup > 0 && gameTime - lastPickup < PICKUP_COOLDOWN_TICKS) {
            return
        }
        if (player.getDistanceSq(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5) > 36.0) {
            return
        }
        val gunStack = player.heldItemMainhand
        val gun = gunStack.item as? IGun ?: return
        val ammoId = GunDataAccessor.getGunData(gun.getGunId(gunStack))?.ammoId ?: return
        val storage = player.world.getTileEntity(pos) as? AmmoStorageTileEntity ?: return
        val sample = ItemStack(LegacyItems.AMMO).also { LegacyItems.AMMO.setAmmoId(it, ammoId) }
        data.setLong(LAST_PICKUP_TAG, gameTime)
        val extracted = storage.extractAmmo(ammoId, sample.maxStackSize, false)
        if (extracted.isEmpty) {
            player.sendStatusMessage(TextComponentTranslation("message.tacz.ammo_storage.no_gun_stock"), true)
            return
        }
        val count = extracted.count
        if (!player.inventory.addItemStackToInventory(extracted) || !extracted.isEmpty) {
            player.dropItem(extracted, false)
        }
        player.inventoryContainer.detectAndSendChanges()
        // 1 秒内连续取同一种弹药：提示里显示累计数量
        val ammoKey = ammoId.toString()
        var accumulated = count
        val lastAccumulate = data.getLong(LAST_ACCUMULATE_TAG)
        if (lastAccumulate > 0 && gameTime - lastAccumulate <= ACCUMULATE_WINDOW_TICKS && data.getString(ACCUMULATE_AMMO_TAG) == ammoKey) {
            accumulated += data.getInteger(ACCUMULATE_COUNT_TAG)
        }
        data.setLong(LAST_ACCUMULATE_TAG, gameTime)
        data.setString(ACCUMULATE_AMMO_TAG, ammoKey)
        data.setInteger(ACCUMULATE_COUNT_TAG, accumulated)
        player.sendStatusMessage(TextComponentTranslation("message.tacz.ammo_storage.picked", sample.displayName, accumulated), true)
        player.world.playSound(null, player.position, SoundEvents.ITEM_ARMOR_EQUIP_IRON, SoundCategory.PLAYERS, 0.8f, 1.0f)
    }

    private companion object {
        const val LAST_PICKUP_TAG: String = "TacAmmoStorageLastPickup"
        const val LAST_ACCUMULATE_TAG: String = "TacAmmoStorageLastAccumulate"
        const val ACCUMULATE_AMMO_TAG: String = "TacAmmoStorageAccumulateAmmo"
        const val ACCUMULATE_COUNT_TAG: String = "TacAmmoStorageAccumulateCount"
        const val PICKUP_COOLDOWN_TICKS: Long = 5
        const val ACCUMULATE_WINDOW_TICKS: Long = 20
    }
}
