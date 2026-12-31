package com.tacz.legacy.client.resource

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.client.resource.index.ClientAttachmentIndex
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import java.util.WeakHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import net.minecraft.client.Minecraft
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import org.lwjgl.opengl.GL11

/**
 * 在后台线程提前读取马上会用到的枪和配件，第一次拿出来时就不会卡顿。
 *
 * 玩家背包里的枪连同第一人称动画一起准备；别人手里、地上、展示架上的枪在第一次要画时开始读取，
 * 读完之前不画（通常只有几帧）。只在渲染线程调用。
 */
internal object GunAssetPreloader {
    private const val INTERVAL_TICKS: Int = 5
    private const val MODEL: Int = 1
    private const val LOW_POLY: Int = 2
    private const val ANIMATION: Int = 4

    private val executor: ExecutorService by lazy {
        Executors.newSingleThreadExecutor { task ->
            Thread(task, "TACZ asset loader").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }
        }
    }

    /** 已经安排读取的部分；重新读取枪包后是新的对象，旧的自动消失 */
    private val requestedGuns = WeakHashMap<GunDisplayInstance, Int>()
    private val requestedAttachments = WeakHashMap<ClientAttachmentIndex, Boolean>()
    private var ticks = 0

    @SubscribeEvent
    fun onClientTick(event: TickEvent.ClientTickEvent) {
        if (event.phase != TickEvent.Phase.END || ++ticks % INTERVAL_TICKS != 0) {
            return
        }
        val inventory = Minecraft.getMinecraft().player?.inventory ?: return
        inventory.mainInventory.forEach(::prepareHeldGun)
        inventory.offHandInventory.forEach(::prepareHeldGun)
    }

    private fun prepareHeldGun(stack: ItemStack) {
        val gun = stack.item as? IGun ?: return
        val displayId = TACZGunPackPresentation.resolveGunDisplayId(TACZGunPackRuntimeRegistry.getSnapshot(), gun.getGunId(stack)) ?: return
        request(TACZClientAssetManager.getGunDisplayInstance(displayId) ?: return, MODEL or ANIMATION)
        AttachmentType.values().forEach { type ->
            if (type != AttachmentType.NONE) {
                TACZClientAssetManager.getAttachmentIndex(gun.getAttachmentId(stack, type))?.let(::request)
            }
        }
    }

    /**
     * 可以画这把枪的模型时返回 true；还没读取时安排后台读取并返回 false。
     * 其他模组正在把物品编译成显示列表时必须立刻画出来，这时直接返回 true，由调用方当场读取。
     */
    fun isReady(gun: GunDisplayInstance, lowPoly: Boolean): Boolean {
        if (gun.isModelLoaded(lowPoly) || GL11.glGetInteger(GL11.GL_LIST_INDEX) != 0) {
            return true
        }
        request(gun, if (lowPoly) LOW_POLY else MODEL)
        return false
    }

    private fun request(gun: GunDisplayInstance, parts: Int) {
        val requested = requestedGuns[gun] ?: 0
        val missing = parts and requested.inv()
        if (missing == 0) {
            return
        }
        requestedGuns[gun] = requested or missing
        executor.execute {
            gun.prepare(missing and LOW_POLY != 0, missing and ANIMATION != 0)
            val texture = if (missing and LOW_POLY != 0) gun.lodModelIfLoaded?.texture else null
            prepareTexture(texture ?: gun.modelTexture)
        }
    }

    private fun request(attachment: ClientAttachmentIndex) {
        if (requestedAttachments.put(attachment, true) == null) {
            executor.execute {
                attachment.attachmentModel
                prepareTexture(attachment.modelTexture)
            }
        }
    }

    private fun prepareTexture(id: ResourceLocation?) {
        id?.let(TACZClientAssetManager::prepareTexture)
    }
}
