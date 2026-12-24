package com.tacz.legacy.common.application.gunsmith

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.item.ItemStack
import net.minecraft.item.crafting.Ingredient
import net.minecraft.util.ResourceLocation

/**
 * 脚本（CraftTweaker / GroovyScript）对枪械工作台配方的修改：添加配方、按 ID / 结果物品移除、清空。
 * 修改叠加在枪包配方之上，枪包重新加载后依然生效。脚本需要在服务端和客户端都执行（两个脚本模组本身就是这样）。
 */
public object GunSmithScriptRecipes {
    private class Addition(
        val id: ResourceLocation,
        val result: ItemStack,
        val ingredients: List<Ingredient>,
        val counts: List<Int>,
        val group: ResourceLocation?,
        val blockId: ResourceLocation?,
    )

    private val additions = LinkedHashMap<ResourceLocation, Addition>()
    private val removedIds = LinkedHashSet<ResourceLocation>()
    private val removedOutputs = ArrayList<(ItemStack) -> Boolean>()
    private var removeAllPackRecipes = false

    /** 每次修改递增，配方缓存据此失效 */
    @Volatile
    internal var revision: Int = 0
        private set

    /**
     * 添加配方。[ingredients] 与 [counts] 一一对应；[group] 为空时按结果类型归类，[blockId] 为空时所有含该分类的工作台都能看到。
     */
    @JvmStatic
    @Synchronized
    public fun addRecipe(
        id: String,
        result: ItemStack,
        ingredients: List<Ingredient>,
        counts: List<Int>,
        group: String?,
        blockId: String?,
    ) {
        require(!result.isEmpty) { "Gun smith recipe $id has an empty result" }
        require(ingredients.isNotEmpty() && ingredients.size == counts.size) { "Gun smith recipe $id needs at least one ingredient" }
        val recipeId = toId(id)
        additions[recipeId] = Addition(recipeId, result.copy(), ingredients.toList(), counts.map { it.coerceAtLeast(1) },
            group?.takeIf { it.isNotBlank() }?.let(::toId), blockId?.takeIf { it.isNotBlank() }?.let(::toId))
        changed("add $recipeId")
    }

    @JvmStatic
    @Synchronized
    public fun removeRecipe(id: String) {
        val recipeId = toId(id)
        additions.remove(recipeId)
        removedIds.add(recipeId)
        changed("remove $recipeId")
    }

    /** 移除结果与 [matcher] 匹配的所有配方（包括枪包配方与之前脚本添加的配方） */
    @JvmStatic
    @Synchronized
    public fun removeByOutput(matcher: (ItemStack) -> Boolean) {
        removedOutputs.add(matcher)
        additions.values.removeIf { matcher(it.result) }
        changed("remove by output")
    }

    /** 移除所有枪包配方（脚本之后添加的配方保留） */
    @JvmStatic
    @Synchronized
    public fun removeAll() {
        removeAllPackRecipes = true
        additions.clear()
        changed("remove all")
    }

    /** 清空所有脚本修改（脚本重载前调用） */
    @JvmStatic
    @Synchronized
    public fun reset() {
        additions.clear()
        removedIds.clear()
        removedOutputs.clear()
        removeAllPackRecipes = false
        changed("reset")
    }

    @Synchronized
    internal fun apply(packRecipes: Map<ResourceLocation, LegacyGunSmithRecipe>, snapshot: TACZRuntimeSnapshot): Map<ResourceLocation, LegacyGunSmithRecipe> {
        val result = LinkedHashMap<ResourceLocation, LegacyGunSmithRecipe>()
        if (!removeAllPackRecipes) {
            packRecipes.forEach { (id, recipe) ->
                if (id !in removedIds && removedOutputs.none { it(recipe.result) }) {
                    result[id] = recipe
                }
            }
        }
        additions.values.forEach { addition ->
            result[addition.id] = LegacyGunSmithRecipe(
                id = addition.id,
                group = addition.group ?: LegacyGunSmithingRuntime.defaultGroupFor(addition.result, snapshot),
                result = addition.result.copy(),
                materials = addition.ingredients.zip(addition.counts) { ingredient, count -> LegacyGunSmithIngredient(ingredient, count) },
                sourceNamespace = addition.id.namespace,
                scripted = true,
                scriptBlockId = addition.blockId,
            )
        }
        return result
    }

    // ---- 脚本里创建 TACZ 物品的辅助方法 ----

    /** 枪械（第一个射击模式、空弹匣，与枪包配方的结果一致） */
    @JvmStatic
    public fun createGun(id: String, count: Int = 1): ItemStack {
        val gunId = toId(id)
        val stack = ItemStack(com.tacz.legacy.common.item.LegacyItems.MODERN_KINETIC_GUN, count.coerceAtLeast(1))
        val gun = com.tacz.legacy.common.item.LegacyItems.MODERN_KINETIC_GUN
        gun.setGunId(stack, gunId)
        val fireMode = com.tacz.legacy.common.resource.GunDataAccessor.getGunData(gunId)?.fireModesSet?.firstOrNull()
            ?.let { raw -> com.tacz.legacy.api.item.gun.FireMode.values().firstOrNull { it.name.equals(raw, ignoreCase = true) } }
        gun.setFireMode(stack, fireMode ?: com.tacz.legacy.api.item.gun.FireMode.UNKNOWN)
        gun.setCurrentAmmoCount(stack, 0)
        gun.setBulletInBarrel(stack, false)
        return stack
    }

    @JvmStatic
    public fun createAmmo(id: String, count: Int = 1): ItemStack =
        ItemStack(com.tacz.legacy.common.item.LegacyItems.AMMO, count.coerceAtLeast(1)).also {
            com.tacz.legacy.common.item.LegacyItems.AMMO.setAmmoId(it, toId(id))
        }

    @JvmStatic
    public fun createAttachment(id: String, count: Int = 1): ItemStack =
        ItemStack(com.tacz.legacy.common.item.LegacyItems.ATTACHMENT, count.coerceAtLeast(1)).also {
            com.tacz.legacy.common.item.LegacyItems.ATTACHMENT.setAttachmentId(it, toId(id))
        }

    private fun changed(action: String) {
        revision++
        TACZLegacy.logger.debug("[GunSmithScript] {}", action)
    }

    private fun toId(value: String): ResourceLocation =
        if (':' in value) ResourceLocation(value) else ResourceLocation(TACZLegacy.MOD_ID, value)
}
