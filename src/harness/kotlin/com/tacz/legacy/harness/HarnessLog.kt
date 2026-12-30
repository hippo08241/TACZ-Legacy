package com.tacz.legacy.harness

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import net.minecraft.item.ItemStack
import java.util.concurrent.ConcurrentHashMap

/** 测试标记的输出；脚本按 `[FocusedSmoke]` 前缀读取 */
internal object HarnessLog {
    private val logged = ConcurrentHashMap.newKeySet<String>()

    @JvmStatic
    fun log(message: String): Unit = TACZLegacy.logger.info("[FocusedSmoke] {}", message)

    @JvmStatic
    fun logOnce(message: String) {
        if (logged.add(message)) log(message)
    }

    @JvmStatic
    fun gunId(stack: ItemStack?): String = (stack?.item as? IGun)?.getGunId(stack)?.toString() ?: "none"

    @JvmStatic
    fun attachmentId(stack: ItemStack?): String = (stack?.item as? IAttachment)?.getAttachmentId(stack)?.toString() ?: "none"
}
