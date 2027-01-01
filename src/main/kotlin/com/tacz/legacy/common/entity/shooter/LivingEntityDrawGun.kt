package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.api.event.GunDrawEvent
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageGunDraw
import com.tacz.legacy.common.resource.GunDataAccessor
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.relauncher.Side
import java.util.function.Supplier

/**
 * 服务端切枪逻辑。与上游 TACZ LivingEntityDrawGun 行为一致。
 */
public class LivingEntityDrawGun(
    private val shooter: EntityLivingBase,
    private val data: ShooterDataHolder,
) {
    public fun draw(gunItemSupplier: Supplier<ItemStack>) {
        val newGunItem = gunItemSupplier.get()
        postDrawEvent(newGunItem)
        data.initialData()
        applyPutAwayTime()
        data.currentGunItem = gunItemSupplier
        data.drawnGunSignature = gunSignature(shooter, newGunItem)
        updatePutAwayTime()
    }

    /**
     * 切到非枪物品（上游对非枪物品同样调用 draw）：重置状态，并把上一把枪的收枪时间计入 drawTimestamp，
     * 这样在收枪动画结束前切回枪械时，抬枪会等收枪完成后才开始。
     */
    public fun holster() {
        if (data.currentGunItem == null) return
        postDrawEvent(shooter.heldItemMainhand)
        data.initialData()
        applyPutAwayTime()
        data.currentGunItem = null
        data.drawnGunSignature = null
        data.currentPutAwayTimeS = 0f
    }

    private fun postDrawEvent(newItem: ItemStack) {
        val previousGunItem = data.currentGunItem?.get() ?: ItemStack.EMPTY
        val logicalSide = if (shooter.world.isRemote) Side.CLIENT else Side.SERVER
        MinecraftForge.EVENT_BUS.post(GunDrawEvent(shooter, previousGunItem, newItem, logicalSide))
        if (!shooter.world.isRemote) {
            TACZNetworkHandler.sendToTrackingEntity(
                ServerMessageGunDraw(shooter.entityId, previousGunItem, newItem), shooter
            )
        }
    }

    /**
     * 与上游 draw 的时间戳计算一致：drawTimestamp 可能在未来（仍在收上一把枪），
     * 否则把上一把枪的收枪时长（不超过它已抬枪的时长）加到当前时间上。
     */
    private fun applyPutAwayTime() {
        val now = GunTime.nowMillis()
        if (data.drawTimestamp == -1L) {
            data.drawTimestamp = now
        }
        data.heatTimestamp = now
        val drawTime = now - data.drawTimestamp
        if (drawTime >= 0) {
            val putAwayMs = (data.currentPutAwayTimeS * 1000).toLong()
            data.drawTimestamp = now + if (drawTime < putAwayMs) drawTime else putAwayMs
        }
    }

    public fun getDrawCoolDown(): Long {
        val supplier = data.currentGunItem ?: return 0L
        val currentGunItem = supplier.get()
        val iGun = currentGunItem.item as? IGun ?: return 0L
        val gunId = iGun.getGunId(currentGunItem)
        val gunData = GunDataAccessor.getGunData(gunId) ?: return -1L
        var coolDown = (gunData.drawTimeS * 1000).toLong() - (GunTime.nowMillis() - data.drawTimestamp)
        coolDown -= 5 // 5ms window for latency
        return if (coolDown < 0) 0L else coolDown
    }

    public companion object {
        /**
         * 生成“快捷栏槽位|枪械 ID”签名。仅比较枪械 ID 无法区分背包中两把相同的枪，
         * 会导致服务端继续引用旧枪（已打空），出现只播放开火动画却不发射子弹的问题。
         */
        @JvmStatic
        public fun gunSignature(shooter: EntityLivingBase, stack: ItemStack): DrawnGun =
            DrawnGun((shooter as? EntityPlayer)?.inventory?.currentItem ?: -1, (stack.item as? IGun)?.getGunId(stack))
    }

    private fun updatePutAwayTime() {
        val supplier = data.currentGunItem
        if (supplier == null) {
            data.currentPutAwayTimeS = 0f
            return
        }
        val gunItem = supplier.get()
        val iGun = gunItem.item as? IGun
        if (iGun != null) {
            val gunData = GunDataAccessor.getGunData(iGun.getGunId(gunItem))
            data.currentPutAwayTimeS = gunData?.putAwayTimeS ?: 0f
        } else {
            data.currentPutAwayTimeS = 0f
        }
    }
}

/** 拿出的是哪个快捷栏槽位（玩家以外为 -1）里的哪把枪 */
public data class DrawnGun(private val slot: Int, private val gunId: ResourceLocation?)
