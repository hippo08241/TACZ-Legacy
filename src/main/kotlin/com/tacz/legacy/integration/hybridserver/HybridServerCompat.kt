package com.tacz.legacy.integration.hybridserver

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.item.IGun
import java.util.WeakHashMap
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.network.play.server.SPacketSetSlot
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent

/**
 * Mohist、CatServer 等 Forge + Spigot 服务端：手里的枪一有变化就在当前 tick 发给持枪的玩家。
 *
 * 这些服务端对只有 NBT 变化的物品每 20 tick 才比较一次（Spigot 的 item-dirty-ticks），
 * 客户端最多晚 1 秒才知道膛内没有子弹：拉栓变慢，还会多打出服务端不承认的一枪。
 * 普通 Forge 服务端每 tick 都会同步，不需要这个处理。
 *
 * 做法参考 Timeless and Classics Zero Legacy（GPLv3）的 HeldGunSync。
 */
internal object HybridServerCompat {
    private class Sent(val slot: Int, val tag: NBTTagCompound?)

    private val sent = WeakHashMap<EntityPlayerMP, Sent>()

    fun init() {
        if (runCatching { Class.forName("org.bukkit.Bukkit", false, javaClass.classLoader) }.isFailure) {
            return
        }
        TACZLegacy.logger.info("Forge + Spigot server found, sending held gun changes every tick.")
        MinecraftForge.EVENT_BUS.register(this)
    }

    @SubscribeEvent
    fun onPlayerTick(event: TickEvent.PlayerTickEvent) {
        val player = event.player as? EntityPlayerMP ?: return
        if (event.phase != TickEvent.Phase.END) {
            return
        }
        val stack = player.heldItemMainhand
        if (stack.item !is IGun) {
            sent.remove(player)
            return
        }
        val slot = player.inventory.currentItem
        val last = sent[player]
        if (last != null && last.slot == slot && last.tag == stack.tagCompound) {
            return
        }
        sent[player] = Sent(slot, stack.tagCompound?.copy())
        // 刚换到手里的枪由原版同步，之后的变化才需要补发
        if (last != null && last.slot == slot) {
            // 窗口 -2：直接写玩家背包的槽位，不受打开的界面影响
            player.connection.sendPacket(SPacketSetSlot(-2, slot, stack))
        }
    }
}
