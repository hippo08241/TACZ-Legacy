package com.tacz.legacy.addon.ammobox

import baubles.api.BaubleType
import baubles.api.IBauble
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack

/**
 * 弹药盒作为饰品。没有启用时仍然是饰品、只是不能再戴上：已经戴着的弹药盒还要能取下来
 * （原版 Baubles 的界面不检查饰品栏里的物品是不是饰品，不是时会崩溃）。
 */
internal object AmmoBoxBauble : IBauble {
    override fun getBaubleType(stack: ItemStack): BaubleType = BaubleType.valueOf(LegacyConfigManager.addons.ammoBoxBaubles.slot.uppercase())

    /** BaublesEX 的 IBauble 多出来的方法，按名称与签名匹配。有专用栏位时只能放进专用栏位 */
    @Suppress("unused")
    fun getTypes(stack: ItemStack): List<Any> = listOfNotNull(BaublesExBridge.typeOf(getBaubleType(stack)))

    override fun canEquip(stack: ItemStack, player: EntityLivingBase): Boolean = LegacyConfigManager.addons.ammoBoxBaubles.enabled

    /** 换弹会改变里面的弹药数量 */
    override fun willAutoSync(stack: ItemStack, player: EntityLivingBase): Boolean = true
}
