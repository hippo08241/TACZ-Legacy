package com.tacz.legacy.common.application.gunsmith

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.item.LegacyBlockItem
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.item.VirtualOemAttachment
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZRecipeDefinition
import com.tacz.legacy.common.resource.TACZRecipeFilterDefinition
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import com.tacz.legacy.common.resource.TACZWorkbenchTabDefinition
import net.minecraft.block.Block
import net.minecraftforge.items.ItemHandlerHelper
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.init.Blocks
import net.minecraft.init.Items
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.item.crafting.Ingredient
import net.minecraft.nbt.JsonToNBT
import net.minecraft.nbt.NBTException
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.JsonUtils
import net.minecraft.util.ResourceLocation
import net.minecraftforge.common.crafting.CraftingHelper
import net.minecraftforge.common.crafting.JsonContext
import net.minecraftforge.oredict.OreDictionary
import net.minecraftforge.fml.common.registry.ForgeRegistries
import java.util.Locale

internal data class LegacyGunSmithIngredient(
    val ingredient: Ingredient,
    val count: Int,
)

internal data class LegacyGunSmithRecipe(
    val id: ResourceLocation,
    val group: ResourceLocation,
    val result: ItemStack,
    val materials: List<LegacyGunSmithIngredient>,
    val sourceNamespace: String,
    /** 脚本（CraftTweaker / GroovyScript）添加的配方 */
    val scripted: Boolean = false,
    /** 脚本配方限定的工作台；null 表示所有拥有该分类的工作台 */
    val scriptBlockId: ResourceLocation? = null,
)

internal data class LegacyGunSmithTab(
    val id: ResourceLocation,
    val displayName: String,
    val icon: ItemStack,
)

internal object LegacyGunSmithingRuntime {
    /** 名字不能按规则换算成矿物词典名的标签 */
    private val VANILLA_TAG_ORES: Map<String, String> = mapOf(
        "minecraft:logs" to "logWood",
        "minecraft:planks" to "plankWood",
        "minecraft:wool" to "blockWool",
        "forge:rods/wooden" to "stickWood",
    )

    private var cachedSnapshot: TACZRuntimeSnapshot? = null
    private var cachedRecipes: Map<ResourceLocation, LegacyGunSmithRecipe> = emptyMap()

    private var cachedScriptRevision: Int = -1

    fun recipes(snapshot: TACZRuntimeSnapshot = TACZGunPackRuntimeRegistry.getSnapshot()): Map<ResourceLocation, LegacyGunSmithRecipe> {
        synchronized(this) {
            val scriptRevision = GunSmithScriptRecipes.revision
            if (cachedSnapshot !== snapshot || cachedScriptRevision != scriptRevision) {
                cachedSnapshot = snapshot
                cachedScriptRevision = scriptRevision
                val packRecipes = snapshot.recipes.values.asSequence()
                    .mapNotNull { parseRecipe(it, snapshot) }
                    .associateBy(LegacyGunSmithRecipe::id)
                cachedRecipes = GunSmithScriptRecipes.apply(packRecipes, snapshot)
            }
            return cachedRecipes
        }
    }

    /** 没有指定分类的脚本配方：按结果物品的类型归类（与枪包配方的默认分组规则一致） */
    internal fun defaultGroupFor(stack: ItemStack, snapshot: TACZRuntimeSnapshot): ResourceLocation {
        val item = stack.item
        return when (item) {
            is IGun -> ResourceLocation(TACZLegacy.MOD_ID, snapshot.guns[item.getGunId(stack)]?.index?.type.orEmpty().ifBlank { "misc" })
            is com.tacz.legacy.api.item.IAmmo -> ResourceLocation(TACZLegacy.MOD_ID, "ammo")
            is IAttachment -> ResourceLocation(TACZLegacy.MOD_ID, snapshot.attachments[item.getAttachmentId(stack)]?.index?.type.orEmpty().ifBlank { "misc" })
            else -> ResourceLocation(TACZLegacy.MOD_ID, "misc")
        }
    }

    fun recipeNamespacesForBlock(
        blockId: ResourceLocation,
        snapshot: TACZRuntimeSnapshot = TACZGunPackRuntimeRegistry.getSnapshot(),
    ): List<String> = visibleRecipes(
        blockId = blockId,
        selectedTab = null,
        selectedNamespaces = emptySet(),
        searchText = "",
        heldStack = ItemStack.EMPTY,
        byHandOnly = false,
        snapshot = snapshot,
    ).map(LegacyGunSmithRecipe::sourceNamespace).distinct().sortedWith(TACZGunPackPresentation.NAMESPACE_ORDER)

    fun tabsForBlock(
        blockId: ResourceLocation,
        snapshot: TACZRuntimeSnapshot = TACZGunPackRuntimeRegistry.getSnapshot(),
    ): List<LegacyGunSmithTab> {
        val configuredTabs = snapshot.blocks[blockId]?.data?.tabs.orEmpty()
        val tabs = if (configuredTabs.isNotEmpty()) configuredTabs else deriveFallbackTabs(blockId, snapshot)
        return tabs.map { definition ->
            LegacyGunSmithTab(
                id = definition.id,
                displayName = TACZGunPackPresentation.localizedText(snapshot, definition.name)
                    ?: TACZGunPackPresentation.prettyResourceName(definition.id),
                icon = buildTabIcon(definition, snapshot),
            )
        }
    }

    fun visibleRecipes(
        blockId: ResourceLocation,
        selectedTab: ResourceLocation?,
        selectedNamespaces: Set<String>,
        searchText: String,
        heldStack: ItemStack,
        byHandOnly: Boolean,
        snapshot: TACZRuntimeSnapshot = TACZGunPackRuntimeRegistry.getSnapshot(),
    ): List<LegacyGunSmithRecipe> {
        val availableTabIds = tabsForBlock(blockId, snapshot).mapTo(linkedSetOf(), LegacyGunSmithTab::id)
        val normalizedSearch = searchText.trim().lowercase(Locale.ROOT)
        return recipes(snapshot).values.asSequence()
            .filter { recipe -> isVisibleForWorkbench(recipe, blockId, availableTabIds, snapshot) }
            .filter { recipe -> selectedTab == null || recipe.group == selectedTab }
            .filter { recipe -> selectedNamespaces.isEmpty() || recipe.sourceNamespace in selectedNamespaces }
            .filter { recipe -> normalizedSearch.isBlank() || matchesSearch(recipe, normalizedSearch) }
            .filter { recipe -> !byHandOnly || matchesHeldItem(recipe.result, heldStack) }
            .sortedWith(recipeOrder(snapshot))
            .toList()
    }

    /**
     * 上游 GunSmithTableScreen.RECIPE_ORDER：产物所属枪包（默认枪包在前）→ 产物索引的 sort → 配方 ID。
     * 产物不属于任何枪包索引的配方（脚本添加的原版物品等）排在最后。
     */
    private fun recipeOrder(snapshot: TACZRuntimeSnapshot): Comparator<LegacyGunSmithRecipe> {
        val keys = HashMap<ResourceLocation, Pair<String, Int>?>()
        fun key(recipe: LegacyGunSmithRecipe) = keys.getOrPut(recipe.id) { resultSortKey(recipe.result, snapshot) }
        return compareBy<LegacyGunSmithRecipe> { if (key(it) == null) 1 else 0 }
            .thenBy(TACZGunPackPresentation.NAMESPACE_ORDER) { key(it)?.first.orEmpty() }
            .thenBy { key(it)?.second ?: 0 }
            .thenBy { it.id.toString() }
    }

    private fun resultSortKey(result: ItemStack, snapshot: TACZRuntimeSnapshot): Pair<String, Int>? {
        val id = resultContentId(result) ?: return null
        val sort = when (result.item) {
            is IGun -> snapshot.guns[id]?.index?.sort
            is IAmmo -> snapshot.ammos[id]?.sort
            is IAttachment -> snapshot.attachments[id]?.index?.sort
            else -> if (id in snapshot.blocks) 0 else null
        } ?: return null
        return id.namespace to sort.coerceIn(0, 65536)
    }

    /** 产物对应的枪包内容 ID（枪、弹药、配件、工作台），其他物品为 null */
    internal fun resultContentId(result: ItemStack): ResourceLocation? = when (val item = result.item) {
        is IGun -> item.getGunId(result)
        is IAmmo -> item.getAmmoId(result)
        is IAttachment -> item.getAttachmentId(result)
        is LegacyBlockItem -> item.getBlockId(result)
        else -> null
    }

    /** “按手持物品筛选”是否对这个物品有意义（上游 shouldFilterByMainHand） */
    internal fun canFilterByHeldItem(stack: ItemStack): Boolean =
        stack.item.let { it is IGun || it is IAttachment || it is IAmmo }

    fun isVisibleForWorkbench(
        recipe: LegacyGunSmithRecipe,
        blockId: ResourceLocation,
        availableTabIds: Set<ResourceLocation> = emptySet(),
        snapshot: TACZRuntimeSnapshot = TACZGunPackRuntimeRegistry.getSnapshot(),
    ): Boolean {
        val resolvedTabIds = if (availableTabIds.isEmpty()) {
            tabsForBlock(blockId, snapshot).mapTo(linkedSetOf(), LegacyGunSmithTab::id)
        } else {
            availableTabIds
        }
        if (resolvedTabIds.isNotEmpty() && recipe.group !in resolvedTabIds) {
            return false
        }
        if (recipe.scripted) {
            // 脚本配方不受枪包的配方过滤器限制，只看是否限定了工作台
            return recipe.scriptBlockId == null || recipe.scriptBlockId == blockId
        }
        val filter = activeRecipeFilter(blockId, snapshot)
        return filter?.allows(recipe.id) ?: true
    }

    fun ingredientCount(player: EntityPlayer, ingredient: LegacyGunSmithIngredient): Int {
        return player.inventory.mainInventory.sumOfMatching(ingredient.ingredient)
    }

    fun canCraft(player: EntityPlayer, recipe: LegacyGunSmithRecipe): Boolean {
        if (player.capabilities.isCreativeMode) {
            return true
        }
        return buildConsumptionPlan(player, recipe) != null
    }

    fun craft(player: EntityPlayer, blockId: ResourceLocation, recipeId: ResourceLocation): ItemStack? {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val recipe = recipes(snapshot)[recipeId] ?: return null
        if (!isVisibleForWorkbench(recipe, blockId, snapshot = snapshot)) {
            return null
        }
        val plan = if (player.capabilities.isCreativeMode) emptyMap() else buildConsumptionPlan(player, recipe) ?: return null
        applyConsumptionPlan(player, plan)
        val output = recipe.result.copy()
        if (!player.world.isRemote) {
            // 与上游一致直接放入背包，背包满时才掉落在脚下（原实现总是生成掉落物，可能被他人捡走）
            ItemHandlerHelper.giveItemToPlayer(player, output.copy())
        }
        player.inventory.markDirty()
        player.inventoryContainer.detectAndSendChanges()
        player.openContainer.detectAndSendChanges()
        return output
    }

    fun packName(snapshot: TACZRuntimeSnapshot, recipe: LegacyGunSmithRecipe): String? {
        val key = snapshot.packInfos[recipe.sourceNamespace]?.name ?: return recipe.sourceNamespace
        return TACZGunPackPresentation.localizedText(snapshot, key) ?: recipe.sourceNamespace
    }

    private fun parseRecipe(definition: TACZRecipeDefinition, snapshot: TACZRuntimeSnapshot): LegacyGunSmithRecipe? {
        val root = definition.raw
        val resultObject = root.getAsJsonObject("result") ?: return null
        val context = JsonContext(definition.id.namespace)
        return runCatching {
            val result = buildResultStack(resultObject, context)
            val materials = root.getAsJsonArray("materials")
                ?.mapNotNull { materialElement -> parseMaterial(materialElement, context) }
                .orEmpty()
            LegacyGunSmithRecipe(
                id = definition.id,
                group = resolveResultGroup(definition.id, resultObject, result, snapshot),
                result = result,
                materials = materials,
                sourceNamespace = definition.id.namespace,
            )
        }.onFailure { throwable ->
            TACZLegacy.logger.warn("Failed to parse gunsmith recipe {}", definition.id, throwable)
        }.getOrNull()
    }

    private fun parseMaterial(element: JsonElement, context: JsonContext): LegacyGunSmithIngredient? {
        if (!element.isJsonObject) {
            return null
        }
        val obj = element.asJsonObject
        val itemElement = obj.get("item") ?: return null
        val ingredient = parseIngredient(itemElement, context)
        val count = JsonUtils.getInt(obj, "count", 1).coerceAtLeast(1)
        return LegacyGunSmithIngredient(ingredient = ingredient, count = count)
    }

    private fun parseIngredient(element: JsonElement, context: JsonContext): Ingredient {
        if (element.isJsonArray) {
            val merged = element.asJsonArray.flatMap { child -> parseIngredient(child, context).matchingStacks.map(ItemStack::copy) }
            return if (merged.isEmpty()) Ingredient.EMPTY else Ingredient.fromStacks(*merged.toTypedArray())
        }
        if (!element.isJsonObject) {
            return CraftingHelper.getIngredient(element, context)
        }
        val obj = element.asJsonObject
        if (obj.has("tag")) {
            val tagId = JsonUtils.getString(obj, "tag")
            return ingredientFromTag(tagId)
        }
        if (obj.has("item")) {
            ModernMaterials.forMissingItem(ResourceLocation(JsonUtils.getString(obj, "item")))?.let { return Ingredient.fromStacks(it) }
        }
        return CraftingHelper.getIngredient(obj, context)
    }

    private fun ingredientFromTag(tagId: String): Ingredient {
        val stacks = resolveTagStacks(tagId)
        return if (stacks.isEmpty()) Ingredient.EMPTY else Ingredient.fromStacks(*stacks.toTypedArray())
    }

    private fun resolveTagStacks(tagId: String): List<ItemStack> {
        val oreName = oreDictionaryName(tagId)
        if (oreName != null) {
            val ores = OreDictionary.getOres(oreName)
            if (!ores.isEmpty()) {
                return ores.map(ItemStack::copy)
            }
        }
        val hardcoded = when (tagId) {
            "forge:glass" -> listOf(
                ItemStack(Item.getItemFromBlock(Blocks.GLASS)),
                ItemStack(Item.getItemFromBlock(Blocks.STAINED_GLASS), 1, OreDictionary.WILDCARD_VALUE),
            )
            "forge:gunpowder" -> listOf(ItemStack(Items.GUNPOWDER))
            "forge:leather" -> listOf(ItemStack(Items.LEATHER))
            "forge:rods/blaze" -> listOf(ItemStack(Items.BLAZE_ROD))
            "minecraft:logs" -> listOf(
                ItemStack(Item.getItemFromBlock(Blocks.LOG), 1, OreDictionary.WILDCARD_VALUE),
                ItemStack(Item.getItemFromBlock(Blocks.LOG2), 1, OreDictionary.WILDCARD_VALUE),
            )
            "minecraft:planks" -> listOf(ItemStack(Item.getItemFromBlock(Blocks.PLANKS), 1, OreDictionary.WILDCARD_VALUE))
            "minecraft:wool" -> listOf(ItemStack(Item.getItemFromBlock(Blocks.WOOL), 1, OreDictionary.WILDCARD_VALUE))
            "forge:rods/wooden" -> listOf(ItemStack(Items.STICK))
            "forge:dusts/redstone" -> listOf(ItemStack(Items.REDSTONE))
            "forge:dusts/glowstone" -> listOf(ItemStack(Items.GLOWSTONE_DUST))
            "forge:gems/diamond" -> listOf(ItemStack(Items.DIAMOND))
            "forge:gems/quartz" -> listOf(ItemStack(Items.QUARTZ))
            "forge:gems/lapis" -> listOf(ItemStack(Items.DYE, 1, 4))
            "forge:ingots/iron" -> listOf(ItemStack(Items.IRON_INGOT))
            "forge:ingots/gold" -> listOf(ItemStack(Items.GOLD_INGOT))
            else -> emptyList()
        }
        if (hardcoded.isNotEmpty()) {
            return hardcoded
        }
        return listOfNotNull(ModernMaterials.forTag(tagId))
    }

    private fun oreDictionaryName(tagId: String): String? {
        VANILLA_TAG_ORES[tagId]?.let { return it }
        if (!tagId.startsWith("forge:")) {
            return null
        }
        val path = tagId.removePrefix("forge:")
        if ('/' !in path) {
            return when (path) {
                "glass" -> "blockGlass"
                "gunpowder" -> "gunpowder"
                "leather" -> "leather"
                else -> path
            }
        }
        val prefix = path.substringBefore('/')
        val material = path.substringAfter('/').split('/', '_', '-')
            .filter(String::isNotBlank)
            .joinToString(separator = "") { segment -> segment.replaceFirstChar { it.titlecase(Locale.ROOT) } }
        val singular = when {
            prefix.endsWith("ies") -> prefix.dropLast(3) + "y"
            prefix.endsWith('s') -> prefix.dropLast(1)
            else -> prefix
        }
        return singular + material
    }

    private fun buildResultStack(result: JsonObject, context: JsonContext): ItemStack {
        val type = JsonUtils.getString(result, "type", "custom").trim().lowercase(Locale.ROOT)
        val stack = when (type) {
            "gun" -> buildGunResult(result, context)
            "ammo" -> buildAmmoResult(result, context)
            "attachment" -> buildAttachmentResult(result, context)
            "custom" -> CraftingHelper.getItemStack(JsonUtils.getJsonObject(result, "item"), context)
            else -> throw IllegalArgumentException("Unsupported gunsmith result type: $type")
        }
        applyExtraNbt(stack, result.get("nbt"))
        return if (stack.isEmpty) ItemStack(LegacyItems.GUN_SMITH_TABLE) else stack
    }

    private fun buildGunResult(result: JsonObject, context: JsonContext): ItemStack {
        val gunId = contextualId(context, result, "id")
        val stack = ItemStack(LegacyItems.MODERN_KINETIC_GUN, JsonUtils.getInt(result, "count", 1).coerceAtLeast(1))
        LegacyItems.MODERN_KINETIC_GUN.setGunId(stack, gunId)
        val firstFireMode = GunDataAccessor.getGunData(gunId)?.fireModesSet?.firstOrNull()?.let(::parseFireMode)
        LegacyItems.MODERN_KINETIC_GUN.setFireMode(stack, firstFireMode ?: FireMode.UNKNOWN)
        LegacyItems.MODERN_KINETIC_GUN.setCurrentAmmoCount(stack, JsonUtils.getInt(result, "ammo_count", 0).coerceAtLeast(0))
        LegacyItems.MODERN_KINETIC_GUN.setBulletInBarrel(stack, false)
        result.getAsJsonObject("attachments")?.entrySet()?.forEach { (typeKey, rawId) ->
            val type = AttachmentType.fromSerializedName(typeKey)
            val attachmentId = rawId.asString.takeIf(String::isNotBlank)?.let { appendNamespace(context.modId, it) } ?: return@forEach
            val attachmentStack = ItemStack(LegacyItems.ATTACHMENT)
            LegacyItems.ATTACHMENT.setAttachmentId(attachmentStack, attachmentId)
            if (type != AttachmentType.NONE && LegacyItems.MODERN_KINETIC_GUN.allowAttachmentType(stack, type)) {
                LegacyItems.MODERN_KINETIC_GUN.installAttachment(stack, attachmentStack)
                if (LegacyItems.MODERN_KINETIC_GUN.getAttachmentId(stack, type) == attachmentId) {
                    return@forEach
                }
            }
            if (type != AttachmentType.NONE) {
                ensureTag(stack).setTag("${IGun.ATTACHMENT_BASE_TAG}${type.name}", attachmentStack.writeToNBT(NBTTagCompound()))
            }
        }
        // 上游 RawGunTableResult：配方未指定的槽位装上默认原厂配件
        VirtualOemAttachment.installDefaults(stack)
        return stack
    }

    private fun buildAmmoResult(result: JsonObject, context: JsonContext): ItemStack {
        val ammoId = contextualId(context, result, "id")
        val stack = ItemStack(LegacyItems.AMMO, JsonUtils.getInt(result, "count", 1).coerceAtLeast(1))
        LegacyItems.AMMO.setAmmoId(stack, ammoId)
        return stack
    }

    private fun buildAttachmentResult(result: JsonObject, context: JsonContext): ItemStack {
        val attachmentId = contextualId(context, result, "id")
        val stack = ItemStack(LegacyItems.ATTACHMENT, JsonUtils.getInt(result, "count", 1).coerceAtLeast(1))
        LegacyItems.ATTACHMENT.setAttachmentId(stack, attachmentId)
        return stack
    }

    private fun resolveResultGroup(
        recipeId: ResourceLocation,
        result: JsonObject,
        resultStack: ItemStack,
        snapshot: TACZRuntimeSnapshot,
    ): ResourceLocation {
        result.get("group")?.let { groupValue ->
            groupValue.asString.takeIf(String::isNotBlank)?.let { return appendNamespace(recipeId.namespace, it) }
        }
        return when (JsonUtils.getString(result, "type", "custom").trim().lowercase(Locale.ROOT)) {
            "gun" -> {
                val gunId = (resultStack.item as? IGun)?.getGunId(resultStack) ?: DefaultAssets.EMPTY_GUN_ID
                val type = snapshot.guns[gunId]?.index?.type.orEmpty().ifBlank { "misc" }
                ResourceLocation(TACZLegacy.MOD_ID, type)
            }
            "ammo" -> ResourceLocation(TACZLegacy.MOD_ID, "ammo")
            "attachment" -> {
                val attachmentId = (resultStack.item as? IAttachment)?.getAttachmentId(resultStack) ?: DefaultAssets.EMPTY_ATTACHMENT_ID
                val type = snapshot.attachments[attachmentId]?.index?.type.orEmpty().ifBlank { "misc" }
                ResourceLocation(TACZLegacy.MOD_ID, type)
            }
            else -> ResourceLocation(TACZLegacy.MOD_ID, "misc")
        }
    }

    private fun activeRecipeFilter(blockId: ResourceLocation, snapshot: TACZRuntimeSnapshot): TACZRecipeFilterDefinition? {
        val shouldApplyFilter = LegacyConfigManager.server.enableTableFilter || blockId != DefaultAssets.DEFAULT_BLOCK_ID
        return if (shouldApplyFilter) TACZGunPackPresentation.resolveRecipeFilter(snapshot, blockId) else null
    }

    private fun deriveFallbackTabs(blockId: ResourceLocation, snapshot: TACZRuntimeSnapshot): List<TACZWorkbenchTabDefinition> {
        val visibleRecipes = recipes(snapshot).values.filter { recipe ->
            val filter = activeRecipeFilter(blockId, snapshot)
            filter?.allows(recipe.id) ?: true
        }
        return visibleRecipes
            .groupBy(LegacyGunSmithRecipe::group)
            .entries
            .sortedBy { it.key.toString() }
            .map { (groupId, _) ->
                TACZWorkbenchTabDefinition(
                    id = groupId,
                    name = null,
                    icon = null,
                ).copy()
            }
    }

    private fun buildTabIcon(definition: TACZWorkbenchTabDefinition, snapshot: TACZRuntimeSnapshot): ItemStack {
        val iconDef = definition.icon
        if (iconDef?.itemId != null) {
            val item = ForgeRegistries.ITEMS.getValue(iconDef.itemId)
            if (item != null) {
                val stack = ItemStack(item)
                applyExtraNbt(stack, iconDef.nbt)
                return stack
            }
        }
        val fallback = recipes(snapshot).values.firstOrNull { it.group == definition.id }?.result?.copy()
        if (fallback != null && !fallback.isEmpty) {
            return fallback
        }
        return createBlockIcon(snapshot, DefaultAssets.DEFAULT_BLOCK_ID)
    }

    internal fun createBlockIcon(snapshot: TACZRuntimeSnapshot, blockId: ResourceLocation): ItemStack {
        val blockEntry = snapshot.blocks[blockId]
        val itemId = blockEntry?.index?.id ?: DefaultAssets.DEFAULT_BLOCK_ID
        val item = ForgeRegistries.ITEMS.getValue(itemId) ?: return ItemStack(LegacyItems.GUN_SMITH_TABLE)
        val stack = ItemStack(item)
        if (item is LegacyBlockItem) {
            item.setBlockId(stack, blockId)
        }
        return stack
    }

    private fun matchesSearch(recipe: LegacyGunSmithRecipe, normalizedSearch: String): Boolean {
        if (normalizedSearch.isBlank()) {
            return true
        }
        return recipe.result.displayName.lowercase(Locale.ROOT).contains(normalizedSearch)
    }

    private fun matchesHeldItem(result: ItemStack, heldStack: ItemStack): Boolean {
        if (!canFilterByHeldItem(heldStack)) {
            return true
        }
        val heldGun = heldStack.item as? IGun
        val heldAmmo = heldStack.item as? IAmmo
        val heldAttachment = heldStack.item as? IAttachment
        val resultGun = result.item as? IGun
        val resultAmmo = result.item as? IAmmo
        val resultAttachment = result.item as? IAttachment
        return when {
            heldGun != null && resultAmmo != null -> resultAmmo.isAmmoOfGun(heldStack, result)
            heldGun != null && resultAttachment != null -> heldGun.allowAttachment(heldStack, result)
            heldAmmo != null && resultGun != null -> heldAmmo.isAmmoOfGun(result, heldStack)
            heldAttachment != null && resultGun != null -> resultGun.allowAttachment(result, heldStack)
            else -> false
        }
    }

    private fun buildConsumptionPlan(player: EntityPlayer, recipe: LegacyGunSmithRecipe): Map<Int, Int>? {
        val available = player.inventory.mainInventory.map(ItemStack::getCount).toMutableList()
        val plan = linkedMapOf<Int, Int>()
        recipe.materials.forEach { material ->
            var remaining = material.count
            player.inventory.mainInventory.forEachIndexed { slot, stack ->
                if (remaining <= 0) {
                    return@forEachIndexed
                }
                if (stack.isEmpty || !material.ingredient.apply(stack)) {
                    return@forEachIndexed
                }
                val canTake = minOf(remaining, available[slot])
                if (canTake <= 0) {
                    return@forEachIndexed
                }
                plan[slot] = (plan[slot] ?: 0) + canTake
                available[slot] -= canTake
                remaining -= canTake
            }
            if (remaining > 0) {
                return null
            }
        }
        return plan
    }

    private fun applyConsumptionPlan(player: EntityPlayer, plan: Map<Int, Int>) {
        plan.forEach { (slot, amount) ->
            player.inventory.decrStackSize(slot, amount)
        }
    }

    private fun applyExtraNbt(stack: ItemStack, element: JsonElement?) {
        if (element == null || element.isJsonNull) {
            return
        }
        val extra = parseCompoundTag(element) ?: return
        val existing = ensureTag(stack)
        existing.merge(extra)
        stack.tagCompound = existing
    }

    private fun parseCompoundTag(element: JsonElement): NBTTagCompound? = try {
        if (element.isJsonObject) {
            JsonToNBT.getTagFromJson(CraftingHelper.GSON.toJson(element))
        } else {
            JsonToNBT.getTagFromJson(element.asString)
        }
    } catch (_: NBTException) {
        null
    }

    private fun appendNamespace(defaultNamespace: String, value: String): ResourceLocation {
        return if (':' in value) ResourceLocation(value) else ResourceLocation(defaultNamespace, value)
    }

    private fun contextualId(context: JsonContext, result: JsonObject, member: String): ResourceLocation =
        appendNamespace(context.modId, JsonUtils.getString(result, member))

    private fun parseFireMode(rawValue: String): FireMode =
        runCatching { FireMode.valueOf(rawValue.uppercase(Locale.ROOT)) }.getOrDefault(FireMode.UNKNOWN)

    private fun ensureTag(stack: ItemStack): NBTTagCompound {
        val existing = stack.tagCompound
        if (existing != null) {
            return existing
        }
        val created = NBTTagCompound()
        stack.tagCompound = created
        return created
    }

    private fun List<ItemStack>.sumOfMatching(ingredient: Ingredient): Int = fold(0) { acc, stack ->
        if (stack.isEmpty || !ingredient.apply(stack)) acc else acc + stack.count
    }
}
