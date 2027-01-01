package com.tacz.legacy.addon.tweaks

import com.tacz.legacy.addon.ammobox.AmmoBoxBaubles
import com.tacz.legacy.addon.tweaks.bullet.BulletRules
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.event.GunShootEvent
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.entity.BulletDamageSources
import net.minecraft.block.material.Material
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.util.DamageSource
import net.minecraft.util.ResourceLocation
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/**
 * 附加内容：操作、数值与子弹的各种调整（移植自 MUKSC 的 TaCZ Tweaks 2.15.0，GPLv3）。
 *
 * 枪的代码在需要的地方调用这里的函数；没有启用时都返回不改变原来行为的结果。
 */
internal object Tweaks {
    /** 没有启用时为 null */
    val config: TweaksConfig?
        get() = LegacyConfigManager.addons.tweaks.takeIf { it.enabled }

    /** 每次设置改变时加一，用来让缓存的枪械数值失效 */
    @Volatile
    var revision: Int = 0
        private set

    fun init() {
        MinecraftForge.EVENT_BUS.register(this)
        BulletRules.init()
        FirstAidCompat.init()
    }

    fun onConfigChanged() {
        revision++
    }

    inline fun isOn(option: TweaksConfig.() -> Boolean): Boolean = config?.option() == true

    inline fun gun(option: TweaksConfig.Gun.() -> Boolean): Boolean = config?.gun?.option() == true

    fun eval(value: GunValue, number: Double): Double = config?.modifiers?.get(value)?.eval(number) ?: number

    fun eval(value: GunValue, number: Float): Float = eval(value, number.toDouble()).toFloat()

    /** 换弹时丢掉弹匣里剩下的子弹 */
    fun discardsMagazine(gunId: ResourceLocation): Boolean =
        gun { reloadDiscardsMagazine && gunId.toString() !in reloadDiscardsMagazineExclusions }

    @SubscribeEvent
    fun onShoot(event: GunShootEvent) {
        if (gun { disableUnderwater } && event.shooter.isInsideOfMaterial(Material.WATER)) {
            event.isCanceled = true
        }
    }

    /** 冒险模式不能改装 */
    fun canRefit(player: EntityPlayer): Boolean = player.capabilities.allowEdit || !isOn { disableRefitOnAdventure }

    /** 有“无尽弹药”效果，或（按设置）带着适合这把枪的创造弹药盒时，射击不消耗弹匣 */
    fun shootsForFree(player: EntityPlayer): Boolean {
        val config = config ?: return false
        val gun = player.heldItemMainhand
        if (gun.item !is IGun) {
            return false
        }
        return player.isPotionActive(EndlessAmmoPotion) || config.infiniteAmmoDisablesConsumption && hasInfiniteAmmo(player, gun)
    }

    private fun hasInfiniteAmmo(player: EntityPlayer, gun: ItemStack): Boolean {
        fun isInfinite(stack: ItemStack): Boolean {
            val box = stack.item as? IAmmoBox ?: return false
            return box.isAmmoBoxOfGun(gun, stack) && (box.isAllTypeCreative(stack) || box.isCreative(stack))
        }
        if ((0 until player.inventory.sizeInventory).any { isInfinite(player.inventory.getStackInSlot(it)) }) {
            return true
        }
        var worn = false
        AmmoBoxBaubles.useWornBoxes(player) { worn = worn || isInfinite(it) }
        return worn
    }

    /** 弹射物保护对子弹有效 */
    @JvmStatic
    fun isReducedByProjectileProtection(source: DamageSource): Boolean =
        isOn { bulletProtection } && source.damageType.startsWith(BulletDamageSources.TYPE_PREFIX)

    /**
     * 是否把枪倾斜。[keyDown] 为倾斜键，只有本地玩家会按下。
     * 没有启用时与枪包的默认行为相同：潜行时倾斜。
     */
    fun isTilting(entity: EntityLivingBase, keyDown: Boolean): Boolean {
        val config = config ?: return entity.isSneaking
        val crawling = IGunOperator.fromLivingEntity(entity).getDataHolder().isCrawling
        if (crawling && config.crawl.tiltGun == TiltGunWhileCrawling.NEVER) {
            return false
        }
        return !config.betterGunTilt && entity.isSneaking ||
            keyDown && (config.gun.tiltGunKeyCancelsSprint || !entity.isSprinting) ||
            crawling && config.crawl.tiltGun == TiltGunWhileCrawling.ALWAYS
    }
}
