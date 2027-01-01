package com.tacz.legacy.addon.ammobox

import baubles.api.BaubleType
import baubles.api.IBauble
import baubles.api.cap.IBaublesItemHandler
import com.tacz.legacy.common.config.LegacyConfigManager
import java.lang.reflect.Method
import net.minecraft.item.Item

/**
 * BaublesEX（Baubles 的分支，模组 ID 与包名都相同）多出来的接口。编译时用的是原版 Baubles 的 jar，所以用反射。
 * 接口不同时抛出 LinkageError，由 [AmmoBoxBaubles] 停用。
 */
internal object BaublesExBridge {
    /** 专用栏位的类型名。栏位图标是 `assets/baubles/textures/gui/slots/ammo_box.png`，名称是语言键 `baubles.ammo_box` */
    private const val SLOT_TYPE: String = "ammo_box"

    private val typeData: Class<*>? = find("baubles.api.registries.TypeData")

    private val contentsChanged: Method by lazy { IBaublesItemHandler::class.java.getMethod("onContentsChanged", Integer.TYPE) }

    val isPresent: Boolean
        get() = typeData != null

    /** 专用栏位的类型；没有专用栏位时为 null */
    private var dedicatedType: Any? = null

    /**
     * 栏位类型要在注册表冻结前登记，数量之后不再改变，所以改了设置要重新启动。
     * 没有启用时也登记（数量为 0）：两边的注册表不一致时无法进入服务器。
     */
    fun registerSlotType(): Unit = linking {
        val config = LegacyConfigManager.addons.ammoBoxBaubles
        val amount = if (config.enabled) config.extraSlots else 0
        val type = typeData!!.getMethod("registerType", String::class.java, Integer::class.java, Integer::class.java, Collection::class.java)
            .invoke(null, SLOT_TYPE, amount, 0, null)
        dedicatedType = type.takeIf { amount > 0 }
    }

    fun registerBauble(item: Item, bauble: IBauble): Unit = linking {
        val query = Class.forName("baubles.lib.util.ItemQuery")
        val key = query.getMethod("of", Item::class.java).invoke(null, item)
        Class.forName("baubles.api.registries.ItemData").getMethod("registerBauble", query, IBauble::class.java).invoke(null, key, bauble)
    }

    /** 栏位里的物品内容变了：与它记下的副本比较，不同时同步给客户端。BaublesEX 的 setChanged 什么都不做 */
    fun notifyChanged(baubles: IBaublesItemHandler, slot: Int) {
        linking { contentsChanged.invoke(baubles, slot) }
    }

    /** 弹药盒能放进的栏位：专用栏位，没有时是 [fallback] 对应的栏位 */
    fun typeOf(fallback: BaubleType): Any? = dedicatedType ?: linking { BaubleType::class.java.getMethod("getExpansion").invoke(fallback) }

    private fun find(name: String): Class<*>? = try {
        Class.forName(name)
    } catch (_: ClassNotFoundException) {
        null
    }

    private inline fun <T> linking(block: () -> T): T = try {
        block()
    } catch (e: ReflectiveOperationException) {
        throw LinkageError("Unknown BaublesEX version", e)
    }
}
