package com.tacz.legacy.common.advancement

import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonObject
import com.tacz.legacy.TACZLegacy
import net.minecraft.advancements.CriteriaTriggers
import net.minecraft.advancements.ICriterionTrigger
import net.minecraft.advancements.PlayerAdvancements
import net.minecraft.advancements.critereon.AbstractCriterionInstance
import net.minecraft.advancements.critereon.EntityPredicate
import net.minecraft.advancements.critereon.ItemPredicate
import net.minecraft.advancements.critereon.MinMaxBounds
import net.minecraft.advancements.critereon.NBTPredicate
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.inventory.EntityEquipmentSlot
import net.minecraft.item.ItemStack
import net.minecraft.util.JsonUtils
import net.minecraft.util.ResourceLocation
import net.minecraftforge.advancements.critereon.ItemPredicates

/** 本模组的进度条件：上游自己的 `gun_refit`、`target_hit`，以及 1.12 原版没有、枪包进度要用到的几种 */
internal object TACZCriteria {
    /** 物品是 items 之一（可选 nbt、count） */
    internal val ITEMS_PREDICATE: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "items")

    private val GUN_REFIT = criterion("gun_refit") { }

    private val TARGET_HIT = criterion("target_hit") { MinMaxBounds.deserialize(it.get("distance")) }

    /** 新版的 minecraft:recipe_crafted */
    internal val RECIPE_CRAFTED = criterion("recipe_crafted") { json ->
        RecipeCrafted(ResourceLocation(JsonUtils.getString(json, "recipe_id")), ItemPredicate.deserializeArray(json.get("ingredients")).toList())
    }

    /** 新版的 minecraft:item_used_on_block；只有本模组的展示类方块会触发 */
    internal val ITEM_USED_ON_BLOCK = criterion("item_used_on_block") { json ->
        ItemUsedOnBlock(JsonUtils.getJsonArray(json, "blocks").map { ResourceLocation(it.asString) }.toSet(), ItemPredicate.deserialize(json.get("item")))
    }

    /** 新版的 minecraft:player_killed_entity：比 1.12 的同名条件多了对玩家和装备的检查 */
    internal val PLAYER_KILLED_ENTITY = criterion("player_killed_entity") { json ->
        PlayerKilledEntity(EntityCondition.parse(json.getAsJsonObject("player")), EntityCondition.parse(json.getAsJsonObject("entity")))
    }

    internal class RecipeCrafted(val recipe: ResourceLocation, val ingredients: List<ItemPredicate>)

    internal class ItemUsedOnBlock(val blocks: Set<ResourceLocation>, val item: ItemPredicate)

    internal class PlayerKilledEntity(val player: EntityCondition, val entity: EntityCondition)

    /** 1.12 的生物条件加上身上装备的条件 */
    internal class EntityCondition(private val predicate: EntityPredicate, private val equipment: Map<EntityEquipmentSlot, ItemPredicate>) {
        fun test(player: EntityPlayerMP, entity: EntityLivingBase): Boolean =
            equipment.all { (slot, item) -> item.test(entity.getItemStackFromSlot(slot)) } && predicate.test(player, entity)

        internal companion object {
            fun parse(json: JsonObject?): EntityCondition = EntityCondition(
                EntityPredicate.deserialize(json),
                json?.getAsJsonObject("equipment")?.entrySet().orEmpty()
                    .associate { (slot, item) -> EntityEquipmentSlot.fromString(slot) to ItemPredicate.deserialize(item) },
            )
        }
    }

    private class ItemsPredicate(json: JsonObject) : ItemPredicate() {
        private val items: Set<ResourceLocation>? =
            if (json.has("items")) JsonUtils.getJsonArray(json, "items").map { ResourceLocation(it.asString) }.toSet() else null
        private val count: MinMaxBounds = MinMaxBounds.deserialize(json.get("count"))
        private val nbt: NBTPredicate = NBTPredicate.deserialize(json.get("nbt"))

        override fun test(item: ItemStack): Boolean =
            !item.isEmpty && (items == null || item.item.registryName in items) && count.test(item.count.toFloat()) && nbt.test(item)
    }

    /** 预初始化时调用一次 */
    internal fun register() {
        ItemPredicates.register(ITEMS_PREDICATE, ::ItemsPredicate)
        listOf(GUN_REFIT, TARGET_HIT, RECIPE_CRAFTED, ITEM_USED_ON_BLOCK, PLAYER_KILLED_ENTITY).forEach { CriteriaTriggers.register(it) }
    }

    /** 改装界面的各种操作之后调用；枪没有变化时不算 */
    internal fun onGunRefit(player: EntityPlayerMP, before: ItemStack, after: ItemStack) {
        if (!ItemStack.areItemStacksEqual(before, after)) {
            GUN_REFIT.trigger(player) { true }
        }
    }

    internal fun onTargetHit(shooter: EntityLivingBase?, distance: Double) {
        TARGET_HIT.trigger(shooter as? EntityPlayerMP ?: return) { it.test(distance.toFloat()) }
    }

    internal fun onItemUsedOnBlock(player: EntityLivingBase, block: ResourceLocation?, item: ItemStack) {
        ITEM_USED_ON_BLOCK.trigger(player as? EntityPlayerMP ?: return) { block in it.blocks && it.item.test(item) }
    }

    private fun <C> criterion(path: String, parse: (JsonObject) -> C) = Criterion(ResourceLocation(TACZLegacy.MOD_ID, path), parse)

    /** 条件触发器的通用部分：记住每个玩家还没完成的条件，触发时逐个检查 */
    internal class Criterion<C>(private val id: ResourceLocation, private val parse: (JsonObject) -> C) : ICriterionTrigger<Criterion.Instance<C>> {
        internal class Instance<C>(id: ResourceLocation, val conditions: C) : AbstractCriterionInstance(id)

        private val listeners = HashMap<PlayerAdvancements, MutableSet<ICriterionTrigger.Listener<Instance<C>>>>()

        override fun getId(): ResourceLocation = id

        override fun addListener(playerAdvancements: PlayerAdvancements, listener: ICriterionTrigger.Listener<Instance<C>>) {
            listeners.getOrPut(playerAdvancements, ::LinkedHashSet).add(listener)
        }

        override fun removeListener(playerAdvancements: PlayerAdvancements, listener: ICriterionTrigger.Listener<Instance<C>>) {
            val remaining = listeners[playerAdvancements] ?: return
            remaining.remove(listener)
            if (remaining.isEmpty()) {
                listeners.remove(playerAdvancements)
            }
        }

        override fun removeAllListeners(playerAdvancements: PlayerAdvancements) {
            listeners.remove(playerAdvancements)
        }

        override fun deserializeInstance(json: JsonObject, context: JsonDeserializationContext): Instance<C> = Instance(id, parse(json))

        /** 该玩家是否还有没完成的这类条件；准备触发数据较慢时先检查 */
        fun isWatchedBy(player: EntityPlayerMP): Boolean = player.advancements in listeners

        fun trigger(player: EntityPlayerMP, test: (C) -> Boolean) {
            val advancements = player.advancements
            // filter 会得到新列表：完成条件时会从 listeners 里移除
            listeners[advancements]?.filter { test(it.criterionInstance.conditions) }?.forEach { it.grantCriterion(advancements) }
        }
    }
}
