package com.tacz.legacy.addon.tweaks.bullet

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.tacz.legacy.common.crafting.ModernEntityNames
import com.tacz.legacy.common.crafting.ModernItemNames
import com.tacz.legacy.common.crafting.ModernTags
import net.minecraft.advancements.critereon.ItemPredicate
import net.minecraft.advancements.critereon.MobEffectsPredicate
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityAgeable
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.SharedMonsterAttributes
import net.minecraft.entity.monster.EntityZombie
import net.minecraft.inventory.EntityEquipmentSlot
import net.minecraft.item.ItemStack
import net.minecraft.nbt.JsonToNBT
import net.minecraft.nbt.NBTException
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTUtil
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.BlockPos
import net.minecraft.world.World
import net.minecraftforge.oredict.OreDictionary

/** 规则适用于哪些方块 */
internal fun interface BlockTest {
    fun test(world: World, pos: BlockPos, state: IBlockState): Boolean

    companion object {
        /** 方块名、`#标签`，或带 type 的条件 */
        fun parse(json: JsonElement): BlockTest {
            if (json.isJsonPrimitive) {
                return named(listOf(json))
            }
            val obj = json.asObject("block")
            return when (val type = obj.string("type")) {
                "all_of" -> obj.list("terms").map(::parse).let { terms -> BlockTest { world, pos, state -> terms.all { it.test(world, pos, state) } } }
                "any_of" -> obj.list("terms").map(::parse).let { terms -> BlockTest { world, pos, state -> terms.any { it.test(world, pos, state) } } }
                "inverted" -> parse(obj.get("term") ?: throw JsonParseException("Missing term")).let { term ->
                    BlockTest { world, pos, state -> !term.test(world, pos, state) }
                }
                "block", "block_tag" -> named(obj.list("values"))
                "regex" -> Regex(obj.string("regex")).let { regex -> BlockTest { _, _, state -> BlockNames.allNames(state).any(regex::matches) } }
                "predicate" -> predicate(obj.obj("predicate") ?: throw JsonParseException("Missing predicate"))
                "tier" -> BlockNames.tier(obj.string("tier")).let { level -> BlockTest { _, _, state -> state.block.getHarvestLevel(state) <= level } }
                "hardness" -> ValueRange.parse(obj.obj("range") ?: JsonObject()).let { range ->
                    BlockTest { world, pos, state -> state.getBlockHardness(world, pos).toDouble() in range }
                }
                else -> unknown("block target type", type)
            }
        }

        private fun named(names: List<JsonElement>): BlockTest {
            val matchers = names.map { BlockNames.matcher(it.asText("block")) }
            return BlockTest { _, _, state -> matchers.any { it(state) } }
        }

        /** 1.20.1 的 BlockPredicate：blocks、tag、state、nbt */
        private fun predicate(json: JsonObject): BlockTest {
            val names = json.oneOrMore("blocks") + json.oneOrMore("block")
            val blocks = (names.map { it.asText("block") } + json.oneOrMore("tag").map { "#${it.asText("tag").removePrefix("#")}" }).map(BlockNames::matcher)
            val properties = json.obj("state")?.entrySet().orEmpty().associate { (name, value) -> name to value.asText(name) }
            val nbt = json.nbt()
            return BlockTest { world, pos, state ->
                blocks.anyOrEmpty { it(state) } && properties.all { (name, value) -> hasProperty(state, name, value) } &&
                    (nbt == null || world.getTileEntity(pos)?.writeToNBT(NBTTagCompound())?.let { NBTUtil.areNBTEquals(nbt, it, true) } == true)
            }
        }

        private fun hasProperty(state: IBlockState, name: String, value: String): Boolean {
            val property = state.propertyKeys.firstOrNull { it.getName() == name } ?: return false
            return state.getValue(property) == BlockNames.parse(property, value)
        }
    }
}

/** 规则适用于哪些实体 */
internal fun interface EntityTest {
    fun test(entity: Entity): Boolean

    companion object {
        /** 1.20.1 原版的实体标签里，规则可能用到而 1.12 没有的 */
        private val VANILLA_TAGS: Map<String, List<String>> = mapOf(
            "minecraft:skeletons" to listOf("minecraft:skeleton", "minecraft:stray", "minecraft:wither_skeleton"),
            "minecraft:raiders" to listOf("minecraft:evoker", "minecraft:vindicator", "minecraft:illusioner", "minecraft:witch"),
            "minecraft:arrows" to listOf("minecraft:arrow", "minecraft:spectral_arrow"),
        )

        /** 实体名、`#标签`，或带 type 的条件 */
        fun parse(json: JsonElement): EntityTest {
            if (json.isJsonPrimitive) {
                return named(listOf(json))
            }
            val obj = json.asObject("entity")
            return when (val type = obj.string("type")) {
                "all_of" -> obj.list("terms").map(::parse).let { terms -> EntityTest { entity -> terms.all { it.test(entity) } } }
                "any_of" -> obj.list("terms").map(::parse).let { terms -> EntityTest { entity -> terms.any { it.test(entity) } } }
                "inverted" -> parse(obj.get("term") ?: throw JsonParseException("Missing term")).let { term -> EntityTest { !term.test(it) } }
                "entity", "entity_tag" -> named(obj.list("values"))
                "regex" -> Regex(obj.string("regex")).let { regex -> EntityTest { ModernEntityNames.allNames(it).any(regex::matches) } }
                "predicate" -> predicate(obj.obj("predicate") ?: throw JsonParseException("Missing predicate"))
                "health" -> health(obj)
                "armor" -> attribute(obj) { it.totalArmorValue.toDouble() }
                "armor_toughness" -> attribute(obj) { it.getEntityAttribute(SharedMonsterAttributes.ARMOR_TOUGHNESS).attributeValue }
                else -> unknown("entity target type", type)
            }
        }

        private fun range(json: JsonObject): ValueRange = ValueRange.parse(json.obj("range") ?: JsonObject())

        private fun attribute(json: JsonObject, value: (EntityLivingBase) -> Double): EntityTest {
            val range = range(json)
            return EntityTest { it is EntityLivingBase && value(it) in range }
        }

        private fun health(json: JsonObject): EntityTest = when (val unit = json.string("unit")) {
            "raw" -> attribute(json) { it.health.toDouble() }
            "percentage" -> attribute(json) { (it.health / it.maxHealth).toDouble() }
            else -> unknown("health unit", unit)
        }

        private fun named(names: List<JsonElement>): EntityTest {
            val ids = HashSet<ResourceLocation>()
            fun add(name: String, visited: Set<String>) {
                if (!name.startsWith("#")) {
                    ids += ModernEntityNames.toLegacy(ResourceLocation(name))
                } else if (name !in visited) {
                    val tag = ResourceLocation(name.substring(1))
                    (BulletRules.entityTag(tag) + VANILLA_TAGS[tag.toString()].orEmpty()).forEach { add(it, visited + name) }
                }
            }
            names.forEach { add(it.asText("entity"), emptySet()) }
            return EntityTest { ModernEntityNames.idOf(it) in ids }
        }

        private val EQUIPMENT: Map<String, EntityEquipmentSlot> = EntityEquipmentSlot.values().associateBy(EntityEquipmentSlot::getName)

        /** 1.20.1 的 EntityPredicate 里 1.12 也能判断的部分；写了别的条件就报错，免得规则的范围变大 */
        fun predicate(json: JsonObject): EntityTest {
            val tests = json.entrySet().map { (name, value) ->
                when (name) {
                    "type" -> parse(value)
                    "nbt" -> json.nbt()!!.let { nbt -> EntityTest { NBTUtil.areNBTEquals(nbt, it.writeToNBT(NBTTagCompound()), true) } }
                    "effects" -> MobEffectsPredicate.deserialize(value).let { effects -> EntityTest { it is EntityLivingBase && effects.test(it) } }
                    "flags" -> value.asObject(name).entrySet().map { (flag, expected) -> flag(flag, expected.asBoolean) }
                        .let { flags -> EntityTest { entity -> flags.all { it.test(entity) } } }
                    "equipment" -> value.asObject(name).entrySet().map { (slot, item) ->
                        val equipmentSlot = EQUIPMENT[slot] ?: unknown("equipment slot", slot)
                        val test = ItemTest.parse(item.asObject(slot))
                        EntityTest { it is EntityLivingBase && test(it.getItemStackFromSlot(equipmentSlot)) }
                    }.let { slots -> EntityTest { entity -> slots.all { it.test(entity) } } }
                    else -> throw JsonParseException("The entity condition '$name' is not supported on Minecraft 1.12")
                }
            }
            return EntityTest { entity -> tests.all { it.test(entity) } }
        }

        private fun flag(name: String, expected: Boolean): EntityTest {
            val value: (Entity) -> Boolean = when (name) {
                "is_on_fire" -> Entity::isBurning
                "is_sneaking" -> Entity::isSneaking
                "is_sprinting" -> Entity::isSprinting
                "is_baby" -> { entity -> entity is EntityAgeable && entity.isChild || entity is EntityZombie && entity.isChild }
                else -> unknown("entity flag", name)
            }
            return EntityTest { value(it) == expected }
        }
    }
}

/** 1.20.1 的 ItemPredicate */
internal object ItemTest {
    val ANY: (ItemStack) -> Boolean = { true }

    fun parse(json: JsonObject): (ItemStack) -> Boolean {
        val rest = JsonObject()
        json.entrySet().filter { it.key !in setOf("items", "item", "tag") }.forEach { (name, value) -> rest.add(name, value) }
        // 剩下的 count、durability、enchantments、potion、nbt 与 1.12 的写法相同
        val details = ItemPredicate.deserialize(rest)
        val names = (json.oneOrMore("items") + json.oneOrMore("item")).map { it.asText("item") }
        val tags = json.oneOrMore("tag").map { it.asText("tag").removePrefix("#") }
        if (names.isEmpty() && tags.isEmpty()) {
            return details::test
        }
        val accepted: List<(ItemStack) -> Boolean> = names.map(::named) + tags.flatMap(ModernTags::existing).map { wanted ->
            { stack: ItemStack -> OreDictionary.itemMatches(wanted, stack, false) }
        }
        return { stack -> accepted.any { it(stack) } && details.test(stack) }
    }

    private fun named(name: String): (ItemStack) -> Boolean {
        val id = ResourceLocation(name)
        val (path, meta) = ModernItemNames.legacy(id) ?: return { stack -> stack.item.registryName == id }
        val legacy = ResourceLocation("minecraft", path)
        return { stack -> stack.item.registryName == legacy && (stack.item.isDamageable || stack.metadata == meta) }
    }
}

private fun JsonObject.nbt(): NBTTagCompound? {
    if (!has("nbt")) return null
    return try {
        JsonToNBT.getTagFromJson(string("nbt"))
    } catch (exception: NBTException) {
        throw JsonParseException("Invalid nbt: ${exception.message}", exception)
    }
}

/** 标签文件的 values：名字，或 { "id": …, "required": … } */
internal fun tagEntries(json: JsonObject): List<String> = (json.get("values") as? JsonArray ?: JsonArray()).map { entry ->
    if (entry.isJsonObject) entry.asJsonObject.string("id") else entry.asText("value")
}
