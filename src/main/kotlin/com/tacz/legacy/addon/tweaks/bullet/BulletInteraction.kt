package com.tacz.legacy.addon.tweaks.bullet

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import net.minecraft.block.state.IBlockState
import net.minecraft.init.Blocks
import net.minecraft.item.ItemStack

/** 一个规则文件。优先级数字小的先判断，相同时先判断限定了子弹的，再判断限定了对象的（上游相同） */
internal interface BulletRule {
    val targets: List<BulletTarget>
    val priority: Int

    /** 限定了方块、实体或盾牌 */
    val isSpecific: Boolean

    companion object {
        val ORDER: Comparator<BulletRule> =
            compareBy<BulletRule> { it.priority }.thenByDescending { it.targets.isNotEmpty() }.thenByDescending { it.isSpecific }
    }
}

internal fun JsonObject.targets(): List<BulletTarget> = oneOrMore("target").map(BulletTarget::parse)

internal fun JsonObject.priority(): Int = int("priority", 0)

/** 子弹怎样破坏方块 */
internal class BlockBreak(json: JsonObject) {
    enum class Type { NEVER, INSTANT, COUNT, FIXED_DAMAGE, DYNAMIC_DAMAGE }

    val type: Type = when (val name = json.string("type")) {
        "never" -> Type.NEVER
        "instant" -> Type.INSTANT
        "count" -> Type.COUNT
        "fixed_damage" -> Type.FIXED_DAMAGE
        "dynamic_damage" -> Type.DYNAMIC_DAMAGE
        else -> unknown("block_break type", name)
    }

    /** COUNT：打几发后破坏 */
    val count: Int = json.int("count", 0).also { if (type == Type.COUNT && it <= 0) throw JsonParseException("Missing count") }

    /** FIXED_DAMAGE：不看子弹伤害的固定值 */
    val damage: Float = json.float("damage", -1f).also { if (type == Type.FIXED_DAMAGE && it < 0) throw JsonParseException("Missing damage") }
    private val modifier: Float = json.float("modifier", 0f)
    private val multiplier: Float = json.float("multiplier", 1f)

    /** 伤害可以累积到下一发 */
    val accumulate: Boolean = json.bool("accumulate", true)
    val replaceWith: IBlockState = if (json.has("replace_with")) BlockNames.state(json.string("replace_with")) else Blocks.AIR.defaultState
    val drop: Boolean = json.bool("drop", false)
    private val hardness: ValueRange? = json.obj("hardness")?.let(ValueRange::parse)
    private val tier: Int? = if (json.has("tier")) BlockNames.tier(json.string("tier")) else null

    /** 不写 hardness 时，基岩这类不可破坏的方块仍然不能破坏 */
    fun accepts(state: IBlockState, hardness: Float): Boolean =
        (this.hardness?.contains(hardness.toDouble()) ?: (hardness >= 0f)) && (tier == null || state.block.getHarvestLevel(state) <= tier)

    fun damageOf(weapon: Float): Float = if (type == Type.FIXED_DAMAGE) damage else (weapon + modifier) * multiplier

    companion object {
        val NEVER: BlockBreak = BlockBreak(JsonObject().apply { addProperty("type", "never") })
    }
}

/** 子弹能否穿过，以及穿过之后伤害的变化 */
internal class Pierce(json: JsonObject) {
    enum class Type { NEVER, DEFAULT, COUNT, DAMAGE }

    val type: Type = when (val name = json.string("type")) {
        "never" -> Type.NEVER
        "default" -> Type.DEFAULT
        "count" -> Type.COUNT
        "damage" -> Type.DAMAGE
        else -> unknown("pierce type", name)
    }
    val count: Int = json.int("count", 0).also { if (type == Type.COUNT && !json.has("count")) throw JsonParseException("Missing count") }

    /** 只有破坏了方块 / 杀死了目标才能穿过 */
    val conditional: Boolean = json.bool("conditional", false)

    // 上游 default 类型的这两个名字写成了驼峰
    val damageFalloff: Float = json.float("damage_falloff", json.float("damageFalloff", 0f))
    val damageMultiplier: Float = json.float("damage_multiplier", json.float("damageMultiplier", 1f))

    /** 穿过而没有破坏方块时也留下弹孔 */
    val renderBulletHole: Boolean = json.bool("render_bullet_hole", false)

    companion object {
        fun of(type: String): Pierce = Pierce(JsonObject().apply { addProperty("type", type) })
    }
}

/** 是否需要、是否消耗枪自己的穿透数 */
internal class GunPierce(val required: Boolean, val consume: Boolean) {
    companion object {
        fun parse(json: JsonObject?, default: Boolean): GunPierce =
            GunPierce(json?.bool("required", default) ?: default, json?.bool("consume", default) ?: default)
    }
}

internal class BlockInteraction(json: JsonObject) : BulletRule {
    override val targets: List<BulletTarget> = json.targets()
    override val priority: Int = json.priority()
    val blocks: List<BlockTest> = json.list("blocks").map(BlockTest::parse)
    override val isSpecific: Boolean get() = blocks.isNotEmpty()
    val blockBreak: BlockBreak = json.obj("block_break")?.let(::BlockBreak) ?: BlockBreak.NEVER
    val pierce: Pierce = json.obj("pierce")?.let(::Pierce) ?: Pierce.of("never")
    val gunPierce: GunPierce = GunPierce.parse(json.obj("gun_pierce"), default = false)

    companion object {
        /** 没有规则适用时：不破坏也不穿过 */
        val DEFAULT: BlockInteraction = BlockInteraction(JsonObject())
    }
}

internal class EntityInteraction(json: JsonObject) : BulletRule {
    override val targets: List<BulletTarget> = json.targets()
    override val priority: Int = json.priority()
    val entities: List<EntityTest> = json.list("entities").map(EntityTest::parse)
    override val isSpecific: Boolean get() = entities.isNotEmpty()
    private val damage: JsonObject = json.obj("damage") ?: JsonObject()
    val damageModifier: DamageModifier = DamageModifier(damage.float("modifier", 0f), damage.float("multiplier", 1f))
    val pierce: Pierce = json.obj("pierce")?.let(::Pierce) ?: Pierce.of("default")
    val gunPierce: GunPierce = GunPierce.parse(json.obj("gun_pierce"), default = true)

    companion object {
        /** 没有规则适用时：与枪的穿透数相同 */
        val DEFAULT: EntityInteraction = EntityInteraction(JsonObject())
    }
}

internal class ShieldInteraction(json: JsonObject) : BulletRule {
    override val targets: List<BulletTarget> = json.targets()
    override val priority: Int = json.priority()
    private val shield: (ItemStack) -> Boolean = json.obj("predicate")?.let(ItemTest::parse) ?: ItemTest.ANY
    override val isSpecific: Boolean get() = shield !== ItemTest.ANY
    private val damage: JsonObject = json.obj("damage") ?: JsonObject()
    private val falloff: Float = damage.float("falloff", 0f)
    private val multiplier: Float = damage.float("multiplier", 1f)

    private val disable: JsonObject? = json.obj("disable")
    val disableTicks: Int = disable?.int("duration", 100) ?: 0
    val disableChance: Float = disable?.float("chance", 1f) ?: 0f
    val disableConditional: Boolean = disable?.bool("conditional", true) ?: true

    private val durability: JsonObject? = json.obj("durability")
    val durabilityConditional: Boolean = durability?.bool("conditional", true) ?: true
    private val durabilityDamage: (Int) -> Int = when (val type = durability?.string("type")) {
        null -> { _ -> 0 }
        "fixed_damage" -> durability.int("damage", -1).let { fixed ->
            if (fixed < 0) throw JsonParseException("Missing damage");
            { _: Int -> fixed }
        }
        "dynamic_damage" -> {
            val modifier = durability.int("modifier", 0)
            val multiplier = durability.float("multiplier", 1f);
            { vanilla: Int -> ((vanilla + modifier) * multiplier).toInt() }
        }
        else -> unknown("durability type", type)
    }

    fun accepts(stack: ItemStack): Boolean = shield(stack)

    /** 透过盾牌的伤害 */
    fun passing(damage: Float): Float = ((damage - falloff) * multiplier).coerceIn(0f, damage)

    /** @param vanilla 原版会扣的耐久 */
    fun durabilityDamage(vanilla: Int): Int = durabilityDamage.invoke(vanilla).coerceAtLeast(0)
}

/** 近战没有打到实体时对方块的作用 */
internal class MeleeInteraction(json: JsonObject) : BulletRule {
    override val targets: List<BulletTarget> = json.targets()
    override val priority: Int = json.priority()
    val blocks: List<BlockTest> = json.list("blocks").map(BlockTest::parse)
    override val isSpecific: Boolean get() = blocks.isNotEmpty()
    val blockBreak: BlockBreak = json.obj("block_break")?.let(::BlockBreak) ?: BlockBreak.NEVER
}

/** 先加后乘 */
internal class DamageModifier(private val flat: Float, private val multiplier: Float) {
    fun apply(damage: Float): Float = (damage + flat) * multiplier
}

/** 读取 TaCZ Tweaks 1.x 的旧格式：没有 type，枪写在 guns 里（上游 data/old） */
internal fun convertOldInteraction(old: JsonObject): JsonObject = JsonObject().apply {
    addProperty("type", "block")
    old.list("guns").takeIf { it.isNotEmpty() }?.let { guns ->
        add("target", JsonObject().apply {
            addProperty("type", "gun")
            add("values", JsonArray().also { array -> guns.forEach(array::add) })
        })
    }
    add("blocks", old.get("blocks") ?: throw JsonParseException("Missing blocks"))
    val blockBreak = old.obj("block_break") ?: throw JsonParseException("Missing block_break")
    add("block_break", blockBreak.copyTo(JsonObject()).apply { addProperty("drop", old.bool("drop", false)) })
    val pierce = old.obj("pierce") ?: throw JsonParseException("Missing pierce")
    add("pierce", pierce.copyTo(JsonObject()).apply {
        if (pierce.string("type") != "never") addProperty("conditional", pierce.string("condition") == "on_break")
    })
    add("gun_pierce", JsonObject().apply {
        addProperty("required", pierce.bool("require_gun_pierce", false))
        addProperty("consume", false)
    })
}

private fun JsonObject.copyTo(target: JsonObject): JsonObject = target.also { entrySet().forEach { (name, value) -> it.add(name, value) } }
