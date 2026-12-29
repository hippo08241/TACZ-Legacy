package com.tacz.legacy.client.animation.third.player

import com.tacz.legacy.TACZLegacy
import dev.kosmx.playerAnim.core.data.KeyframeAnimation
import dev.kosmx.playerAnim.core.data.gson.AnimationSerializing
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.ITextComponent
import java.io.InputStream
import java.util.Locale

/** 枪包 `assets/<命名空间>/player_animator/<路径>.json` 里的玩家动作（上游 PlayerAnimatorAssetManager） */
internal object PlayerAnimationAssets {
    /** display 没有指定 player_animator_3rd 时使用 */
    val DEFAULT_ID: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "rifle_default.player_animation")

    @Volatile
    private var animations: Map<ResourceLocation, Map<String, KeyframeAnimation>> = emptyMap()

    fun contains(id: ResourceLocation): Boolean = id in animations

    fun find(id: ResourceLocation, name: String): KeyframeAnimation? = animations[id]?.get(name)

    /** 读取 [ids] 引用的文件；[open] 按资源路径打开枪包内的文件，不存在时返回 null */
    fun reload(ids: Set<ResourceLocation>, open: (ResourceLocation) -> InputStream?) {
        animations = ids.mapNotNull { id ->
            try {
                open(ResourceLocation(id.namespace, "player_animator/${id.path}.json"))?.use { id to parse(it) }
            } catch (e: Exception) {
                TACZLegacy.logger.warn("Failed to read player animation: {}", id, e)
                null
            }
        }.toMap()
    }

    /** 一个文件里可以有多个动作，按小写名称索引 */
    internal fun parse(stream: InputStream): Map<String, KeyframeAnimation> =
        AnimationSerializing.deserializeAnimation(stream).mapNotNull { animation ->
            (animation.extraData["name"] as? String)?.let { plainText(it).lowercase(Locale.ENGLISH) to animation }
        }.toMap()

    /** Emotecraft 格式的名称可以是文本组件 */
    private fun plainText(name: String): String =
        runCatching { ITextComponent.Serializer.jsonToComponent(name)?.unformattedText }.getOrNull() ?: name.replace("\"", "")
}
