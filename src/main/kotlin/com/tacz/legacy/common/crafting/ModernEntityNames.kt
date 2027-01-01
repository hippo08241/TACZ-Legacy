package com.tacz.legacy.common.crafting

import com.tacz.legacy.common.entity.MultiPartTargets
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityList
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.util.ResourceLocation

/** 1.13 起改了名字的生物。枪包和从 1.20.1 拿来的设置文件用的是新名字 */
internal object ModernEntityNames {
    val PLAYER: ResourceLocation = ResourceLocation("minecraft", "player")

    private val RENAMED: Map<String, String> = mapOf(
        "iron_golem" to "villager_golem",
        "snow_golem" to "snowman",
        "evoker" to "evocation_illager",
        "evoker_fangs" to "evocation_fangs",
        "vindicator" to "vindication_illager",
        "illusioner" to "illusion_illager",
        "zombified_piglin" to "zombie_pigman",
        "end_crystal" to "ender_crystal",
        "experience_orb" to "xp_orb",
        "experience_bottle" to "xp_bottle",
        "eye_of_ender" to "eye_of_ender_signal",
        "firework_rocket" to "fireworks_rocket",
        "command_block_minecart" to "commandblock_minecart",
    )

    /** 换成 1.12 的名字；没有改名的原样返回 */
    fun toLegacy(id: ResourceLocation): ResourceLocation =
        if (id.namespace == "minecraft") RENAMED[id.path]?.let { ResourceLocation("minecraft", it) } ?: id else id

    /** 1.12 的名字；多部件实体按本体，玩家在 1.12 没有注册名 */
    fun idOf(entity: Entity): ResourceLocation? {
        val root = MultiPartTargets.rootOf(entity)
        return if (root is EntityPlayer) PLAYER else EntityList.getKey(root)
    }

    /** 这个实体的旧名字与新名字 */
    fun allNames(entity: Entity): List<String> {
        val id = idOf(entity) ?: return emptyList()
        return listOf(id.toString()) + RENAMED.filterValues { id.namespace == "minecraft" && it == id.path }.keys.map { "minecraft:$it" }
    }
}
