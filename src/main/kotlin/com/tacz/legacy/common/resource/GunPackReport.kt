package com.tacz.legacy.common.resource

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
import com.tacz.legacy.common.config.MaterialSubstituteConfigRead
import com.tacz.legacy.common.crafting.ModernTagIngredient
import com.tacz.legacy.common.crafting.PackRecipes
import com.tacz.legacy.common.crafting.RecipeProblem
import java.nio.charset.Charset
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.TextComponentTranslation
import net.minecraft.util.text.translation.LanguageMap
import net.minecraftforge.fml.common.registry.ForgeRegistries

/** `/tacz packs` 和 `/tacz issues` 的内容（装了哪些枪包、哪些文件没能读进来），以及缺少材料的日志警告 */
internal object GunPackReport {
    /** 每种材料在日志里举出的配方数量 */
    private const val EXAMPLE_RECIPES: Int = 3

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
        val all = snapshot.issues + recipeProblems(snapshot).map { (id, problem) -> "Recipe $id: ${problem.reason}" }
        return if (namespace == null) all else all.filter { namespace in it }
    }

    /** 游戏里没有、也没有替代物品的材料 → 因此做不出来的配方，影响最多的在前 */
    internal fun missingMaterials(snapshot: TACZRuntimeSnapshot = TACZGunPackRuntimeRegistry.getSnapshot()): Map<String, List<ResourceLocation>> {
        val missing = LinkedHashMap<String, MutableList<ResourceLocation>>()
        recipeProblems(snapshot).forEach { (id, problem) -> problem.missing.forEach { missing.getOrPut(it, ::ArrayList) += id } }
        // 本模组自己的工作台配方也用同样的规则
        ForgeRegistries.RECIPES.entries.filter { it.key.namespace == TACZLegacy.MOD_ID }.forEach { (id, recipe) ->
            recipe.ingredients.filterIsInstance<ModernTagIngredient>().mapNotNull(ModernTagIngredient::missingMaterial).distinct()
                .forEach { missing.getOrPut(it, ::ArrayList) += id }
        }
        return missing.entries.sortedByDescending { it.value.size }.associate { it.key to it.value }
    }

    /** 有做不出来的配方时，在日志里说明缺少什么、怎样解决 */
    internal fun warnMissingMaterials() {
        val messages = missingMaterialMessages()
        val localized = messages.map { (key, args) -> TextComponentTranslation(key, *args.toTypedArray()).unformattedText }
        // 日志用系统的默认编码保存；写不出当前语言的文字时全是问号，这时改用英文
        val encoder = Charset.defaultCharset().newEncoder()
        val lines = if (localized.all(encoder::canEncode)) localized else {
            val english = GunPackReport::class.java.getResourceAsStream("/assets/tacz/lang/en_us.lang").use(LanguageMap::parseLangFile)
            messages.map { (key, args) -> String.format(english.getValue(key), *args.toTypedArray()) }
        }
        lines.forEach { TACZLegacy.logger.warn("{}", it) }
    }

    /** 警告的每一行：语言键和参数 */
    private fun missingMaterialMessages(): List<Pair<String, List<Any>>> = buildList {
        fun line(key: String, vararg args: Any) = add("log.tacz.missing_materials.$key" to args.toList())
        MaterialSubstituteConfigRead.unresolved().forEach { (material, items) -> line("unknown_substitute", "$material=${items.joinToString()}") }
        val missing = missingMaterials()
        if (missing.isEmpty()) {
            return@buildList
        }
        line("title", missing.values.flatten().distinct().size)
        missing.forEach { (material, recipes) ->
            val examples = recipes.take(EXAMPLE_RECIPES).joinToString() + if (recipes.size > EXAMPLE_RECIPES) ", ..." else ""
            line("entry", material, recipes.size, examples)
        }
        line("fix")
        line("fix_backport")
        line("fix_config", "${missing.keys.first()}=minecraft:diamond")
        line("fix_pack")
        line("list")
    }

    private fun recipeProblems(snapshot: TACZRuntimeSnapshot): Map<ResourceLocation, RecipeProblem> =
        LegacyGunSmithingRuntime.problems(snapshot) + PackRecipes.crafting(snapshot).problems
}
