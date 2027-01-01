package com.tacz.legacy.common.foundation

import net.minecraft.util.ResourceLocation
import java.util.concurrent.ConcurrentHashMap

/** 物品 NBT 里的 id 每 tick、每帧都要读很多次；同样的文字只解析一次 */
internal object ResourceIds {
    /** NBT 的内容可能由别人决定，所以限制数量；超过后照常解析，只是不再记住 */
    private const val MAX_ENTRIES: Int = 4096
    private val known = ConcurrentHashMap<String, ResourceLocation>()

    fun of(text: String): ResourceLocation = known[text] ?: ResourceLocation(text).also {
        if (known.size < MAX_ENTRIES) {
            known[text] = it
        }
    }
}
