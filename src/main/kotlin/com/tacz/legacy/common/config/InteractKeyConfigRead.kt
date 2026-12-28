package com.tacz.legacy.common.config

import net.minecraft.block.Block
import net.minecraft.block.BlockAnvil
import net.minecraft.block.BlockBed
import net.minecraft.block.BlockButton
import net.minecraft.block.BlockDoor
import net.minecraft.block.BlockFenceGate
import net.minecraft.block.BlockShulkerBox
import net.minecraft.block.BlockSign
import net.minecraft.block.BlockTrapDoor
import net.minecraft.block.material.Material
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

    /**
     * 원작의 기본 블록 태그 `tacz:interact_key/whitelist`에 해당하는 1.12 블록. 원작이 바닐라 태그
     * (문·버튼·울타리 문 등)로 지정한 것은 [isDefaultInteractBlockType]에서 블록 종류로 판단한다.
     */
    private val DEFAULT_BLOCKS: Set<ResourceLocation> = parse(
        listOf(
            "beacon", "brewing_stand", "chest", "crafting_table", "enchanting_table", "ender_chest", "furnace",
            "lit_furnace", "hopper", "lever", "trapped_chest",
        ).map { "minecraft:$it" } + listOf(
            "gun_smith_table", "workbench_a", "workbench_b", "workbench_c", "statue", "gun_pegboard", "glow_gun_pegboard",
            "gun_display_case", "ammo_storage", "ammo_storage_gold", "ammo_storage_diamond",
        ).map { "tacz:$it" },
    )

    /** 원작의 기본 엔티티 태그 `tacz:interact_key/whitelist` 중 1.12에 있는 것. */
    private val DEFAULT_ENTITIES: Set<ResourceLocation> = parse(
        listOf("minecart", "chest_minecart", "item_frame", "boat", "mule", "villager", "horse").map { "minecraft:$it" },
    )

    internal fun canInteractBlock(block: Block): Boolean {
        val id = block.registryName ?: return false
        return canInteract(InteractListType.BLOCK, id, isDefaultInteractBlockType(block))
    }

    internal fun canInteractBlock(id: ResourceLocation): Boolean = canInteract(InteractListType.BLOCK, id, false)

    internal fun canInteractEntity(id: ResourceLocation): Boolean = canInteract(InteractListType.ENTITY, id, false)

    /** 블랙리스트(설정) → 화이트리스트(설정) → 원작 기본 목록 순서 */
    private fun canInteract(type: InteractListType, id: ResourceLocation, defaultType: Boolean): Boolean {
        val current = lists
        if (current.blacklist[type]?.contains(id) == true) {
            return false
        }
        val defaults = if (type == InteractListType.BLOCK) DEFAULT_BLOCKS else DEFAULT_ENTITIES
        return current.whitelist[type]?.contains(id) == true || id in defaults || defaultType
    }

    private fun isDefaultInteractBlockType(block: Block): Boolean = when (block) {
        is BlockButton, is BlockFenceGate, is BlockBed, is BlockAnvil, is BlockShulkerBox, is BlockSign -> true
        is BlockDoor, is BlockTrapDoor -> block.defaultState.material === Material.WOOD
        else -> false
    }

    private fun parse(configData: List<String>): Set<ResourceLocation> =
        configData.asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .mapNotNull { raw -> runCatching { ResourceLocation(raw) }.getOrNull() }
            .toCollection(LinkedHashSet())
}
