package com.tacz.legacy.addon.ammobox

import baubles.api.BaublesApi
import baubles.api.cap.BaublesCapabilities
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.common.item.LegacyItems
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumFacing
import net.minecraft.util.ResourceLocation
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.common.capabilities.Capability
import net.minecraftforge.common.capabilities.ICapabilityProvider
import net.minecraftforge.event.AttachCapabilitiesEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/** 直接使用 Baubles 的类，只能由 [AmmoBoxBaubles] 调用 */
internal object BaublesBridge {
    private val CAPABILITY_ID: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "bauble")

    fun preInit() {
        if (BaublesExBridge.isPresent) {
            BaublesExBridge.registerSlotType()
        } else {
            MinecraftForge.EVENT_BUS.register(this)
        }
    }

    fun init() {
        if (BaublesExBridge.isPresent) {
            BaublesExBridge.registerBauble(LegacyItems.AMMO_BOX, AmmoBoxBauble)
        }
    }

    fun wornBoxes(player: EntityPlayer): List<ItemStack> {
        val baubles = BaublesApi.getBaublesHandler(player) ?: return emptyList()
        return (0 until baubles.slots).map(baubles::getStackInSlot).filter { it.item is IAmmoBox }
    }

    fun useWornBoxes(player: EntityPlayer, action: (ItemStack) -> Unit) {
        val baubles = BaublesApi.getBaublesHandler(player) ?: return
        for (slot in 0 until baubles.slots) {
            val stack = baubles.getStackInSlot(slot)
            if (stack.item !is IAmmoBox) {
                continue
            }
            if (player.world.isRemote) {
                // 饰品栏比手里的枪先同步到客户端：这时客户端预测换弹会从新数量里再扣一次，所以只计算、不改内容，以服务端为准
                action(stack.copy())
            } else {
                action(stack)
                if (BaublesExBridge.isPresent) BaublesExBridge.notifyChanged(baubles, slot) else baubles.setChanged(slot, true)
            }
        }
    }

    /** 原版 Baubles：给物品附加饰品能力。BaublesEX 只认它自己附加的能力，所以在那里改为登记（见 [BaublesExBridge]） */
    @SubscribeEvent
    fun attachCapability(event: AttachCapabilitiesEvent<ItemStack>) {
        if (event.`object`.item is IAmmoBox) {
            event.addCapability(CAPABILITY_ID, Provider)
        }
    }

    private object Provider : ICapabilityProvider {
        override fun hasCapability(capability: Capability<*>, facing: EnumFacing?): Boolean =
            capability === BaublesCapabilities.CAPABILITY_ITEM_BAUBLE

        override fun <T : Any?> getCapability(capability: Capability<T>, facing: EnumFacing?): T? =
            if (capability === BaublesCapabilities.CAPABILITY_ITEM_BAUBLE) BaublesCapabilities.CAPABILITY_ITEM_BAUBLE.cast(AmmoBoxBauble) else null
    }
}
