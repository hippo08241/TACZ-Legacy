package com.tacz.legacy.common.config

import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.AxisAlignedBB
import java.util.regex.Pattern

/**
 * 서버 설정 HeadShotAABB(엔티티별 머리 판정 범위) 해석 결과.
 * 다시 읽을 때는 새 맵을 만든 뒤 한 번에 교체한다 — 통합 서버에서는 설정을 다시 읽는 스레드(클라이언트 설정 화면, /tacz reload)와
 * 판정하는 서버 스레드가 달라서, 기존처럼 비우고 다시 채우면 그 사이에 빈 목록을 보거나 동시 수정 예외가 날 수 있었다.
 */
internal object HeadShotAabbConfigRead {
    @Volatile
    private var aabbByEntityId: Map<ResourceLocation, AxisAlignedBB> = emptyMap()

    private val pattern: Pattern = Pattern.compile(
        "^([a-z0-9_.-]+:[a-z0-9/._-]+)\\s*\\[([-+]?[0-9]*\\.?[0-9]+),\\s*([-+]?[0-9]*\\.?[0-9]+),\\s*([-+]?[0-9]*\\.?[0-9]+),\\s*([-+]?[0-9]*\\.?[0-9]+),\\s*([-+]?[0-9]*\\.?[0-9]+),\\s*([-+]?[0-9]*\\.?[0-9]+),*\\s*]$"
    )

    internal fun reload(entries: List<String>): Unit {
        val parsed = LinkedHashMap<ResourceLocation, AxisAlignedBB>()
        entries.forEach { raw -> parse(raw)?.let { (id, aabb) -> parsed[id] = aabb } }
        aabbByEntityId = parsed
    }

    internal fun getAabb(id: ResourceLocation): AxisAlignedBB? = aabbByEntityId[id]

    private fun parse(raw: String): Pair<ResourceLocation, AxisAlignedBB>? {
        val matcher = pattern.matcher(raw.trim())
        if (!matcher.find()) {
            return null
        }
        val id = ResourceLocation(matcher.group(1))
        val values = (2..7).map { matcher.group(it).toDouble() }
        return id to AxisAlignedBB(values[0], values[1], values[2], values[3], values[4], values[5])
    }
}
