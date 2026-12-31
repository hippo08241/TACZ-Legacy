package com.tacz.legacy.common.resource

import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
import com.tacz.legacy.common.crafting.PackRecipes
import net.minecraft.util.ResourceLocation

/** `/tacz packs` 和 `/tacz issues` 的内容：装了哪些枪包、哪些文件没能读进来 */
internal object GunPackReport {
    internal class Pack(
        val namespace: String,
        val name: String,
        val version: String,
        val guns: Int,
        val attachments: Int,
        val ammos: Int,
        val recipes: Int,
    )

    internal fun packs(snapshot: TACZRuntimeSnapshot = TACZGunPackRuntimeRegistry.getSnapshot()): List<Pack> {
        fun Set<ResourceLocation>.countOf(namespace: String): Int = count { it.namespace == namespace }
        val recipes = LegacyGunSmithingRuntime.recipes(snapshot).values.filterNot { it.scripted }.map { it.id } + PackRecipes.crafting(snapshot).recipes.map { it.id }
        return snapshot.packInfos.toSortedMap(TACZGunPackPresentation.NAMESPACE_ORDER).map { (namespace, info) ->
            Pack(
                namespace = namespace,
                name = TACZGunPackPresentation.localizedText(snapshot, info.name) ?: namespace,
                version = info.version,
                guns = snapshot.guns.keys.countOf(namespace),
                attachments = snapshot.attachments.keys.countOf(namespace),
                ammos = snapshot.ammos.keys.countOf(namespace),
                recipes = recipes.toSet().countOf(namespace),
            )
        }
    }

    /** [namespace] 不为空时只留下提到它的问题 */
    internal fun issues(namespace: String? = null, snapshot: TACZRuntimeSnapshot = TACZGunPackRuntimeRegistry.getSnapshot()): List<String> {
        val recipes = LegacyGunSmithingRuntime.problems(snapshot) + PackRecipes.crafting(snapshot).problems
        val all = snapshot.issues + recipes.map { (id, problem) -> "Recipe $id: ${problem.reason}" }
        return if (namespace == null) all else all.filter { namespace in it }
    }
}
