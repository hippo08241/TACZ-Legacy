package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.addon.ammobox.AmmoBoxBaubles
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.BoltType
import com.tacz.legacy.common.resource.GunCombatData
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.items.ItemHandlerHelper
import org.luaj.vm2.lib.jse.CoerceJavaToLua

/**
 * 服务端卸弹（把弹匣与膛内的子弹退回背包）。与上游 TACZ LivingEntityUnload + GunAmmoUnloadHelper 一致。
 */
public class LivingEntityUnload(
    private val shooter: EntityLivingBase,
    private val data: ShooterDataHolder,
    private val draw: LivingEntityDrawGun,
    private val shoot: LivingEntityShoot,
    private val melee: LivingEntityMelee,
) {
    /** 主动卸弹：换弹、拉栓、切枪、射击/近战冷却、瞄准、冲刺中都不执行 */
    public fun unloadAmmo() {
        if (shooter.world.isRemote || !shooter.isEntityAlive || (shooter is EntityPlayer && shooter.isSpectator)) {
            return
        }
        if (data.reloadStateType.isReloading() || data.isBolting || draw.getDrawCoolDown() != 0L ||
            shoot.getShootCoolDown() != 0L || melee.getMeleeCoolDown() != 0L ||
            data.isAiming || data.aimingProgress > 0f || data.sprintTimeS > 0f || shooter.isSprinting
        ) {
            return
        }
        if (Tweaks.gun { !allowUnload }) {
            return
        }
        val held = data.heldGun() ?: return
        // 只处理当前主手上的那把枪
        if (held.stack !== shooter.heldItemMainhand || !canUnloadAmmo(held.iGun, held.stack, held.gunData)) {
            return
        }
        // 枪械脚本导出了 unload_ammo 时交给脚本处理（上游 ModernKineticGunItem.unloadAmmo）
        val scriptFunc = GunScriptHooks.find(held.gunData, "unload_ammo")
        if (scriptFunc != null) {
            val api = TACZGunScriptAPI.create(shooter, data, held.stack)
            GunScriptHooks.run(held.gunData, "unload_ammo", { unloadAmmo(shooter, held.stack, held.iGun, held.gunData, unloadsBarrel()); Unit }) {
                scriptFunc.call(CoerceJavaToLua.coerce(api))
                Unit
            }
            return
        }
        unloadAmmo(shooter, held.stack, held.iGun, held.gunData, unloadsBarrel())
    }

    public companion object {
        /**
         * 这把枪是否支持卸弹：无限弹药、燃料、背包直读的枪不支持；
         * 带数据脚本的枪（如逐发装填的霰弹枪）需要在枪械数据里写明 allow_ammo_unload，或由脚本导出 unload_ammo。
         */
        @JvmStatic
        public fun canUnloadAmmo(iGun: IGun, stack: ItemStack, gunData: GunCombatData): Boolean {
            if (gunData.isReloadInfinite || iGun.useInventoryAmmo(stack)) {
                return false
            }
            val type = gunData.reloadType.lowercase()
            if (type == "fuel" || type == "inventory") {
                return false
            }
            return gunData.scriptId == null || gunData.allowAmmoUnload || GunScriptHooks.find(gunData, "unload_ammo") != null
        }

        /** 是否连同膛内的一发一起卸出（附加内容：操作调整） */
        private fun unloadsBarrel(): Boolean = !Tweaks.gun { !unloadBulletInBarrel }

        /** 可以卸出的子弹数（弹匣 + 闭膛枪的膛内一发） */
        @JvmStatic
        public fun loadedAmmoCount(iGun: IGun, stack: ItemStack, gunData: GunCombatData): Int {
            val chambered = gunData.boltType != BoltType.OPEN_BOLT && iGun.hasBulletInBarrel(stack) && unloadsBarrel()
            return iGun.getCurrentAmmoCount(stack).coerceAtLeast(0) + if (chambered) 1 else 0
        }

        /**
         * 卸出弹匣与膛内子弹并退回（上游 GunAmmoUnloadHelper）：创造模式、无限弹药、燃料不生成退回物品，
         * 使用虚拟弹药的枪退回虚拟弹药，否则优先放回同种弹药的弹药盒，剩下的给到背包（放不下就掉在脚下）。
         *
         * @param unloadBarrel 是否同时卸出闭膛枪的膛内一发
         * @param amount 弹匣卸出数量；0 保留弹匣，-1 清空弹匣
         * @param needCheckAmmo 为 false（创造模式）时不生成退回物品
         * @return 实际卸出的子弹数（含膛内）；无效取值、背包直读或客户端调用返回 0
         */
        @JvmStatic
        @JvmOverloads
        public fun unloadAmmo(
            shooter: EntityLivingBase,
            stack: ItemStack,
            iGun: IGun,
            gunData: GunCombatData,
            unloadBarrel: Boolean = true,
            amount: Int = -1,
            needCheckAmmo: Boolean = IGunOperator.fromLivingEntity(shooter).needCheckAmmo(),
        ): Int {
            if (amount < -1 || shooter.world.isRemote || iGun.useInventoryAmmo(stack)) {
                return 0
            }
            val currentAmmo = iGun.getCurrentAmmoCount(stack).coerceAtLeast(0)
            val magazineAmmo = if (amount == -1) currentAmmo else minOf(currentAmmo, amount)
            val chambered = unloadBarrel && gunData.boltType != BoltType.OPEN_BOLT && iGun.hasBulletInBarrel(stack)
            val unloaded = magazineAmmo + if (chambered) 1 else 0
            if (unloaded == 0) {
                return 0
            }
            val returnAmmo = needCheckAmmo &&
                !gunData.isReloadInfinite && !gunData.reloadType.equals("fuel", ignoreCase = true)
            val dummyAmmo = iGun.useDummyAmmo(stack)
            val ammoId = gunData.ammoId
            val stackSize = ammoId?.let { TACZGunPackRuntimeRegistry.getSnapshot().ammos[it]?.stackSize } ?: 0
            // 普通弹药缺少定义时不卸弹，避免清空弹匣后无法生成退回的弹药
            if (returnAmmo && !dummyAmmo && (ammoId == null || stackSize <= 0)) {
                return 0
            }

            if (magazineAmmo > 0) {
                iGun.setCurrentAmmoCount(stack, currentAmmo - magazineAmmo)
            }
            if (chambered) {
                iGun.setBulletInBarrel(stack, false)
            }
            if (!returnAmmo) {
                return unloaded
            }
            if (dummyAmmo) {
                iGun.addDummyAmmoAmount(stack, unloaded)
                return unloaded
            }
            var remaining = if (shooter is EntityPlayer) returnToAmmoBoxes(shooter, ammoId!!, stackSize, unloaded) else unloaded
            while (remaining > 0) {
                val count = minOf(remaining, stackSize)
                val ammoStack = ItemStack(LegacyItems.AMMO, count)
                LegacyItems.AMMO.setAmmoId(ammoStack, ammoId)
                if (shooter is EntityPlayer) {
                    ItemHandlerHelper.giveItemToPlayer(shooter, ammoStack)
                } else {
                    shooter.entityDropItem(ammoStack, 0.0f)
                }
                remaining -= count
            }
            return unloaded
        }

        private fun returnToAmmoBoxes(player: EntityPlayer, ammoId: ResourceLocation, stackSize: Int, amount: Int): Int {
            var remaining = amount
            val inventory = player.inventory
            for (slot in 0 until inventory.sizeInventory) {
                if (remaining <= 0) {
                    break
                }
                remaining -= returnToAmmoBox(inventory.getStackInSlot(slot), ammoId, stackSize, remaining)
            }
            if (remaining > 0) {
                AmmoBoxBaubles.useWornBoxes(player) { remaining -= returnToAmmoBox(it, ammoId, stackSize, remaining) }
            }
            return remaining
        }

        /** @return 放进这个弹药盒的数量 */
        private fun returnToAmmoBox(boxStack: ItemStack, ammoId: ResourceLocation, stackSize: Int, amount: Int): Int {
            val box = boxStack.item as? IAmmoBox ?: return 0
            if (box.isCreative(boxStack) || box.isAllTypeCreative(boxStack) || ammoId != box.getAmmoId(boxStack)) {
                return 0
            }
            val current = box.getAmmoCount(boxStack)
            if (current < 0) {
                return 0
            }
            val capacity = stackSize.toLong() * LegacyConfigManager.server.ammoBoxStackSize * (box.getAmmoLevel(boxStack) + 1L)
            val space = (minOf(capacity, Int.MAX_VALUE.toLong()) - current).coerceAtLeast(0L)
            val accepted = minOf(space, amount.toLong()).toInt()
            if (accepted > 0) {
                box.setAmmoCount(boxStack, current + accepted)
            }
            return accepted
        }
    }
}
