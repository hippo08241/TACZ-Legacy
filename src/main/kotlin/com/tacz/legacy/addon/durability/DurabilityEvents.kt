package com.tacz.legacy.addon.durability

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.event.GunFinishReloadEvent
import com.tacz.legacy.api.event.GunFireEvent
import com.tacz.legacy.api.event.GunReloadEvent
import com.tacz.legacy.api.event.GunShootEvent
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.item.VirtualOemAttachment
import net.minecraft.enchantment.EnchantmentDurability
import net.minecraft.enchantment.EnchantmentHelper
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.init.Enchantments
import net.minecraft.init.SoundEvents
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.network.play.server.SPacketSoundEffect
import net.minecraft.util.SoundCategory
import net.minecraft.util.SoundEvent
import net.minecraftforge.event.AnvilUpdateEvent
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.items.ItemHandlerHelper
import java.util.WeakHashMap

/** 服务端的磨损、卡弹与铁砧修理。只有玩家开枪才会磨损（与上游相同） */
internal object DurabilityEvents {
    /** 正在排除卡弹的玩家：到 [endTick] 时还拿着同一把卡住的枪才算完成 */
    private class Clearing(val gun: ItemStack, val endTick: Int)

    private val clearing = WeakHashMap<EntityPlayer, Clearing>()

    /** 服务端没有动画数据，客户端报告的时间只在这个范围内有效 */
    private const val MIN_CLEAR_TICKS: Int = 10
    private val maxClearTicks: Int
        get() = (LegacyConfigManager.addons.durability.jamClearTime * 20).toInt().coerceAtLeast(MIN_CLEAR_TICKS)

    @SubscribeEvent
    fun onShoot(event: GunShootEvent) {
        if (event.logicalSide == Side.SERVER && event.shooter is EntityPlayer && GunDurability.blocked(event.gunItemStack) != null) {
            event.isCanceled = true
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun onFire(event: GunFireEvent) {
        if (!GunDurability.enabled || event.logicalSide != Side.SERVER) return
        val player = event.shooter as? EntityPlayer ?: return
        val gun = event.gunItemStack
        val iGun = gun.item as? IGun ?: return
        if (GunDurability.blocked(gun) != null) {
            event.isCanceled = true
            return
        }
        if (player.isCreative && !LegacyConfigManager.addons.durability.wearInCreative) return
        // 坏了的配件在下一次开枪时掉下来
        if (detachBroken(player, gun, iGun) { _, damage, profile -> damage >= profile.maxDurability }) return

        val profile = GunDurability.profile(gun)
        if (profile != null) {
            if (GunDurability.damage(gun) >= profile.maxDurability) return
            if (player.rng.nextFloat() < profile.jamChance(GunDurability.remaining(gun.tagCompound, profile))) {
                GunDurability.setJammed(gun, true)
            }
            val unbreaking = EnchantmentHelper.getEnchantmentLevel(Enchantments.UNBREAKING, gun)
            // 与上游相同：耐久附魔生效时，枪和配件都不磨损
            if (EnchantmentDurability.negateDamage(gun, unbreaking, player.rng)) return
            wear(player, gun, profile)
        }
        val operator = IGunOperator.fromLivingEntity(player)
        GunDurability.forEachAttachment(gun, iGun) { type, tag, attachment ->
            val used = when (type) {
                AttachmentType.SCOPE -> operator.getSynIsAiming()
                AttachmentType.LASER -> player.isSneaking || operator.getDataHolder().isCrawling
                else -> true
            }
            if (used) {
                GunDurability.setDamage(tag, GunDurability.damage(tag) + 1, attachment)
            }
        }
    }

    private fun wear(player: EntityPlayer, gun: ItemStack, profile: DurabilityProfile) {
        val damage = GunDurability.damage(gun) + 1
        GunDurability.setDamage(gun, damage, profile)
        // 开过枪之后，铁砧的累积惩罚清零（与上游相同）
        gun.tagCompound?.removeTag("RepairCost")
        if (damage >= profile.maxDurability) {
            playTo(player, SoundEvents.ENTITY_ITEM_BREAK)
        }
    }

    /** 扩容弹匣每次换弹也磨损一点；这次换弹会用坏的，开始换弹时就掉下来，换上的就是普通弹匣 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun onReload(event: GunReloadEvent) {
        if (!GunDurability.enabled || event.logicalSide != Side.SERVER) return
        val player = event.entity as? EntityPlayer ?: return
        val iGun = event.gunItemStack.item as? IGun ?: return
        detachBroken(player, event.gunItemStack, iGun) { type, damage, profile ->
            type == AttachmentType.EXTENDED_MAG && damage + 1 >= profile.maxDurability
        }
    }

    @SubscribeEvent
    fun onFinishReload(event: GunFinishReloadEvent) {
        if (!GunDurability.enabled || event.logicalSide != Side.SERVER || event.entity !is EntityPlayer) return
        val iGun = event.gunItemStack.item as? IGun ?: return
        GunDurability.forEachAttachment(event.gunItemStack, iGun) { type, tag, profile ->
            if (type == AttachmentType.EXTENDED_MAG) {
                GunDurability.setDamage(tag, GunDurability.damage(tag) + 1, profile)
            }
        }
    }

    /** 把用坏的配件拆下来还给玩家，一次只拆一个。@return 是否拆了配件 */
    private fun detachBroken(player: EntityPlayer, gun: ItemStack, iGun: IGun, broken: (AttachmentType, Int, DurabilityProfile) -> Boolean): Boolean {
        var found: Pair<AttachmentType, NBTTagCompound>? = null
        GunDurability.forEachAttachment(gun, iGun) { type, tag, profile ->
            if (found == null && broken(type, GunDurability.damage(tag), profile)) {
                GunDurability.setDamage(tag, profile.maxDurability, profile)
                found = type to tag
            }
        }
        val type = found?.first ?: return false
        val attachment = iGun.getAttachment(gun, type)
        iGun.unloadAttachment(gun, type)
        // 原厂配件拆下后直接消失
        if (!VirtualOemAttachment.isMarked(attachment)) {
            ItemHandlerHelper.giveItemToPlayer(player, attachment)
        }
        if (type == AttachmentType.EXTENDED_MAG) {
            LegacyGunRefitRuntime.refundLoadedAmmo(gun, player.isCreative).refundStacks.forEach { ItemHandlerHelper.giveItemToPlayer(player, it) }
        }
        playTo(player, SoundEvents.ENTITY_ITEM_BREAK)
        return true
    }

    private fun playTo(player: EntityPlayer, sound: SoundEvent) {
        (player as? EntityPlayerMP)?.connection?.sendPacket(
            SPacketSoundEffect(sound, SoundCategory.PLAYERS, player.posX, player.posY, player.posZ, 1f, 0.6f),
        )
    }

    /** 客户端按下检视键开始排除卡弹；[durationMs] 是客户端的检视动画长度 */
    fun startClearing(player: EntityPlayerMP, durationMs: Int) {
        val gun = player.heldItemMainhand
        if (GunDurability.blocked(gun) != GunDurability.Blocked.JAMMED) return
        val ticks = (durationMs / 50).coerceIn(MIN_CLEAR_TICKS, maxClearTicks)
        clearing[player] = Clearing(gun, player.ticksExisted + ticks)
    }

    @SubscribeEvent
    fun onPlayerTick(event: TickEvent.PlayerTickEvent) {
        if (clearing.isEmpty() || event.side != Side.SERVER || event.phase != TickEvent.Phase.END) return
        val current = clearing[event.player] ?: return
        // 换了枪或开始换弹就中断，要重新按键
        if (event.player.heldItemMainhand !== current.gun || IGunOperator.fromLivingEntity(event.player).getSynReloadState().stateType.isReloading()) {
            clearing.remove(event.player)
        } else if (event.player.ticksExisted >= current.endTick) {
            clearing.remove(event.player)
            GunDurability.setJammed(current.gun, false)
        }
    }

    /** 用修理材料在铁砧上修理。两把同样的枪合并由原版处理，不同的枪不能合并（RepairContainerMixin） */
    @SubscribeEvent
    fun onAnvil(event: AnvilUpdateEvent) {
        val left = event.left
        val profile = GunDurability.profile(left) ?: return
        val damage = GunDurability.damage(left)
        if (damage == 0 || !profile.repairMaterial.matches(event.right)) return
        val repair = repair(damage, event.right.count, profile)
        val output = left.copy()
        GunDurability.setDamage(output, repair.damage, profile)
        var cost = repair.cost
        val name = event.name
        if (!name.isNullOrBlank() && name != left.displayName) {
            output.setStackDisplayName(name)
            cost++
        } else if (name.isNullOrBlank() && left.hasDisplayName()) {
            output.clearCustomName()
            cost++
        }
        event.output = output
        event.cost = cost
        event.materialCost = repair.used
    }

    internal class Repair(val damage: Int, val used: Int, val cost: Int)

    /** 每个材料修好最大耐久的 1/[DurabilityProfile.repairCost]，按用掉的个数收经验 */
    internal fun repair(damage: Int, available: Int, profile: DurabilityProfile): Repair {
        val step = (profile.maxDurability / profile.repairCost).coerceAtLeast(1)
        val used = minOf((damage + step - 1) / step, available)
        return Repair((damage - used * step).coerceAtLeast(0), used, Math.round(profile.xpCost * used).coerceAtLeast(1))
    }

    /** 两把枪（两个配件）的 ID 不同，不能在铁砧上合并 */
    @JvmStatic
    fun isMismatched(left: ItemStack, right: ItemStack): Boolean {
        if (right.isEmpty || left.item !== right.item || GunDurability.profile(left) == null) return false
        return when (val item = left.item) {
            is IGun -> item.getGunId(left) != item.getGunId(right)
            is IAttachment -> item.getAttachmentId(left) != item.getAttachmentId(right)
            else -> false
        }
    }
}
