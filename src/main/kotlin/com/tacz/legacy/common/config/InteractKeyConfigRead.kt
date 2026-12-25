package com.tacz.legacy.common.config

import net.minecraft.util.ResourceLocation

internal enum class InteractListType {
    BLOCK,
    ENTITY,
}

/**
 * 서버 설정의 상호작용 키 화이트리스트/블랙리스트 해석 결과(블랙리스트 우선).
 * [HeadShotAabbConfigRead]와 같은 이유로 새 목록을 만든 뒤 한 번에 교체한다.
 */
internal object InteractKeyConfigRead {
    private class Lists(
        val whitelist: Map<InteractListType, Set<ResourceLocation>>,
        val blacklist: Map<InteractListType, Set<ResourceLocation>>,
    )

    @Volatile
    private var lists: Lists = Lists(emptyMap(), emptyMap())

    internal fun reload(
        blockWhitelist: List<String>,
        entityWhitelist: List<String>,
        blockBlacklist: List<String>,
        entityBlacklist: List<String>,
    ): Unit {
        lists = Lists(
            whitelist = mapOf(InteractListType.BLOCK to parse(blockWhitelist), InteractListType.ENTITY to parse(entityWhitelist)),
            blacklist = mapOf(InteractListType.BLOCK to parse(blockBlacklist), InteractListType.ENTITY to parse(entityBlacklist)),
        )
    }

    internal fun canInteractBlock(id: ResourceLocation): Boolean = canInteract(InteractListType.BLOCK, id)

    internal fun canInteractEntity(id: ResourceLocation): Boolean = canInteract(InteractListType.ENTITY, id)

    private fun canInteract(type: InteractListType, id: ResourceLocation): Boolean {
        val current = lists
        if (current.blacklist[type]?.contains(id) == true) {
            return false
        }
        return current.whitelist[type]?.contains(id) == true
    }

    private fun parse(configData: List<String>): Set<ResourceLocation> =
        configData.asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .mapNotNull { raw -> runCatching { ResourceLocation(raw) }.getOrNull() }
            .toCollection(LinkedHashSet())
}
