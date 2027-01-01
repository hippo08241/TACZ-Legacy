package com.tacz.legacy.addon.tweaks.bullet

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.tacz.legacy.common.foundation.LegacyParticleNames
import net.minecraft.block.Block
import net.minecraft.block.state.IBlockState
import net.minecraft.item.Item
import net.minecraft.util.EnumParticleTypes
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.Vec3d

/** 子弹碰到方块或实体之后发生了什么 */
internal enum class HitOutcome(val blockKey: String, val entityKey: String) {
    HIT("hit", "hit"),
    PIERCE("pierce", "pierce"),

    /** 破坏了方块 / 杀死了实体 */
    FINISH("break", "kill"),
}

/** 一条附带条件的效果。规则文件里 hit、pierce、break（实体为 kill）各有一组 */
internal abstract class ConditionalEffect(json: JsonObject) {
    val targets: List<BulletTarget> = json.targets()
    val blocks: List<BlockTest> = json.list("blocks").map(BlockTest::parse)
    val entities: List<EntityTest> = json.list("entities").map(EntityTest::parse)
}

internal class ParticleEffect(json: JsonObject) : ConditionalEffect(json) {
    /** 1.20.1 的写法：`minecraft:block minecraft:stone`；`%s` 会换成命中的方块 */
    private val particle: String = json.string("particle")
    val position: Coordinates = Coordinates.parse(json.obj("position"))
    val delta: Coordinates = Coordinates.parse(json.obj("delta"))
    val speed: Double = json.float("speed", 0f).toDouble()
    val count: Int = json.int("count", 1)
    val force: Boolean = json.bool("force", false)
    val duration: Int = json.int("duration", 1)

    /** 发给客户端的粒子；[color] 不为 null 时是带颜色的红石粒子 */
    class Resolved(val type: EnumParticleTypes, val args: IntArray, val color: Vec3d?)

    private val fixed: Resolved? = if (BLOCK_PLACEHOLDER in particle) null else resolve(particle, null)

    fun resolve(hit: IBlockState?): Resolved = fixed ?: resolve(particle, hit)

    private fun resolve(text: String, hit: IBlockState?): Resolved {
        val words = text.trim().split(Regex("\\s+"))
        val name = words[0].removePrefix("minecraft:")
        if (name == "item") {
            val item = BlockNames.item(words.getOrElse(1) { throw JsonParseException("Missing item in particle '$text'") })
            return Resolved(EnumParticleTypes.ITEM_CRACK, intArrayOf(Item.getIdFromItem(item.item), item.metadata), null)
        }
        val resolved = LegacyParticleNames.resolve(words[0]) ?: throw JsonParseException("Minecraft 1.12 has no particle '${words[0]}'")
        if (resolved.kind == LegacyParticleNames.Kind.BLOCK_STATE) {
            val block = words.getOrElse(1) { throw JsonParseException("Missing block in particle '$text'") }
            val state = if (block == BLOCK_PLACEHOLDER) hit ?: throw JsonParseException("$BLOCK_PLACEHOLDER only works for blocks") else BlockNames.state(block)
            return Resolved(resolved.type, intArrayOf(Block.getStateId(state)), null)
        }
        val color = if (resolved.type == EnumParticleTypes.REDSTONE) words.drop(1).take(3).mapNotNull(String::toDoubleOrNull).takeIf { it.size == 3 } else null
        return Resolved(resolved.type, IntArray(0), color?.let { (red, green, blue) -> Vec3d(red, green, blue) })
    }

    private companion object {
        const val BLOCK_PLACEHOLDER: String = "%s"
    }
}

/** 位置或范围。relative 相对命中点，local 相对命中点并以子弹前进方向为 z 轴 */
internal class Coordinates(private val type: Type, private val offset: Vec3d) {
    enum class Type { ABSOLUTE, RELATIVE, LOCAL }

    fun position(origin: Vec3d, forward: Vec3d): Vec3d = when (type) {
        Type.ABSOLUTE -> offset
        Type.RELATIVE -> origin.add(offset)
        Type.LOCAL -> origin.add(rotated(forward))
    }

    /** 作为随机范围使用：不包含命中点。上游把命中点的坐标也算了进去，relative 和 local 因此没法用 */
    fun delta(forward: Vec3d): Vec3d = if (type == Type.LOCAL) rotated(forward) else offset

    private fun rotated(forward: Vec3d): Vec3d {
        val z = forward.normalize()
        val left = Vec3d(0.0, 1.0, 0.0).crossProduct(z).let { if (it.lengthSquared() < 1.0e-6) Vec3d(1.0, 0.0, 0.0) else it.normalize() }
        val up = z.crossProduct(left)
        return left.scale(offset.x).add(up.scale(offset.y)).add(z.scale(offset.z))
    }

    companion object {
        fun parse(json: JsonObject?): Coordinates {
            if (json == null) {
                return Coordinates(Type.RELATIVE, Vec3d.ZERO)
            }
            val type = when (val name = json.string("type")) {
                "absolute" -> Type.ABSOLUTE
                "relative" -> Type.RELATIVE
                "local" -> Type.LOCAL
                else -> unknown("coordinates type", name)
            }
            return Coordinates(type, Vec3d(json.float("x", 0f).toDouble(), json.float("y", 0f).toDouble(), json.float("z", 0f).toDouble()))
        }
    }
}

internal class SoundEffect(json: JsonObject) : ConditionalEffect(json) {
    val sound: ResourceLocation = ResourceLocation(json.string("sound"))
    val volume: Float = json.float("volume", 1f)
    val pitch: Float = json.float("pitch", 1f)
    private val range: Float? = if (json.has("range")) json.float("range", 0f) else null

    /** 多远以内的玩家能收到；没有写时与原版声音相同 */
    val reach: Double = (range ?: (16f * volume.coerceAtLeast(1f))).toDouble()
}

/** bullet_particles、bullet_sounds 里 type 为 block 或 entity 的规则 */
internal class HitEffects<T : ConditionalEffect>(json: JsonObject, parse: (JsonObject) -> T, key: (HitOutcome) -> String) : BulletRule {
    override val targets: List<BulletTarget> = json.targets()
    override val priority: Int = json.priority()
    val blocks: List<BlockTest> = json.list("blocks").map(BlockTest::parse)
    val entities: List<EntityTest> = json.list("entities").map(EntityTest::parse)
    override val isSpecific: Boolean get() = blocks.isNotEmpty() || entities.isNotEmpty()
    private val effects: Map<HitOutcome, List<T>> =
        HitOutcome.values().associateWith { outcome -> json.oneOrMore(key(outcome)).map { parse(it.asObject(key(outcome))) } }

    fun of(outcome: HitOutcome): List<T> = effects.getValue(outcome)
}

/** 飞行中每隔 interval tick 播放 */
internal class ConstantSounds(json: JsonObject) : BulletRule {
    override val targets: List<BulletTarget> = json.targets()
    override val priority: Int = json.priority()
    override val isSpecific: Boolean get() = false
    val interval: Int = json.int("interval", 0).also { if (it <= 0) throw JsonParseException("Missing interval") }
    val sounds: List<SoundEffect> = json.oneOrMore("sounds").map { SoundEffect(it.asObject("sounds")) }
}

/** 从玩家身边掠过时按距离播放，使用第一个 threshold 不小于距离的 */
internal class WhizzSounds(json: JsonObject) : BulletRule {
    class Near(val threshold: Double, val sounds: List<SoundEffect>)

    override val targets: List<BulletTarget> = json.targets()
    override val priority: Int = json.priority()
    override val isSpecific: Boolean get() = false
    private val sounds: List<Near> = json.list("sounds").map { entry ->
        val near = entry.asObject("sounds")
        if (!near.has("threshold")) throw JsonParseException("Missing threshold")
        Near(near.float("threshold", 0f).toDouble(), near.oneOrMore("sound").map { SoundEffect(it.asObject("sound")) })
    }.sortedBy(Near::threshold)

    fun at(distance: Double): List<SoundEffect> = sounds.firstOrNull { distance <= it.threshold }?.sounds.orEmpty()
}
