package com.tacz.legacy.common.config

import net.minecraft.entity.Entity
import net.minecraft.entity.EntityList
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.util.ResourceLocation

/**
 * 열화상 조준경 대상 규칙(원작 1.2.0 ThermalImagingHelper). 원작은 엔티티 태그
 * `tacz:thermal_imaging/blacklist`·`whitelist`를 쓰지만 1.12에는 엔티티 태그가 없어 클라이언트 설정
 * ScopeThermalBlacklist·ScopeThermalWhitelist로 대신한다. 블랙리스트가 우선하고, 생물은 기본으로 열원,
 * 생물이 아닌 엔티티는 화이트리스트에 있을 때만 열원이다.
 * [InteractKeyConfigRead]와 같이 새 목록을 만든 뒤 한 번에 교체한다(렌더 스레드에서 읽음).
 */
internal object ThermalImagingConfigRead {
    /** 1.12의 플레이어는 엔티티 등록 이름이 없어 원작과 같은 이름을 붙인다. */
    private val PLAYER_ID = ResourceLocation("minecraft", "player")

    private class Lists(val blacklist: Set<ResourceLocation>, val whitelist: Set<ResourceLocation>)

    @Volatile
    private var lists: Lists = Lists(setOf(ResourceLocation("minecraft", "armor_stand")), emptySet())

    internal fun reload(blacklist: List<String>, whitelist: List<String>): Unit {
        lists = Lists(parse(blacklist), parse(whitelist))
    }

    /** 엔티티 종류만 본 판정(살아 있는지·투명한지 등은 호출하는 쪽에서 확인). */
    @JvmStatic
    fun isHeatSource(entity: Entity): Boolean = isHeatSourceType(entityTypeId(entity), entity is EntityLivingBase)

    internal fun isHeatSourceType(id: ResourceLocation?, living: Boolean): Boolean {
        val current = lists
        if (id != null && id in current.blacklist) {
            return false
        }
        return living || (id != null && id in current.whitelist)
    }

    internal fun entityTypeId(entity: Entity): ResourceLocation? =
        if (entity is EntityPlayer) PLAYER_ID else EntityList.getKey(entity)

    private fun parse(configData: List<String>): Set<ResourceLocation> =
        configData.asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .mapNotNull { raw -> runCatching { ResourceLocation(raw) }.getOrNull() }
            .toCollection(LinkedHashSet())
}
