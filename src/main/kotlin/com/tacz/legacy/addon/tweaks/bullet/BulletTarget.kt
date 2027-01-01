package com.tacz.legacy.addon.tweaks.bullet

import com.google.gson.JsonElement
import com.google.gson.JsonParseException
import com.tacz.legacy.common.entity.EntityKineticBullet
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.util.ResourceLocation
import java.util.Locale
import kotlin.math.sqrt

/** 用来选择规则的一发子弹；近战时没有子弹 */
internal class Shot(val bullet: EntityKineticBullet?, val weaponId: ResourceLocation, val damage: Float)

/** 规则适用于哪些枪、弹药、伤害、速度的子弹 */
internal fun interface BulletTarget {
    fun test(shot: Shot): Boolean

    companion object {
        fun parse(json: JsonElement): BulletTarget {
            val obj = json.asObject("target")
            return when (val type = obj.string("type")) {
                "all_of" -> obj.list("terms").map(::parse).let { terms -> BulletTarget { shot -> terms.all { it.test(shot) } } }
                "any_of" -> obj.list("terms").map(::parse).let { terms -> BulletTarget { shot -> terms.any { it.test(shot) } } }
                "inverted" -> parse(obj.get("term") ?: throw JsonParseException("Missing term")).let { term -> BulletTarget { !term.test(it) } }
                "gun" -> ids(obj.list("values")).let { guns -> BulletTarget { it.weaponId in guns } }
                "category" -> obj.list("values").map { it.asText("category") }.toSet().let { categories ->
                    BulletTarget { shot ->
                        TACZGunPackRuntimeRegistry.getSnapshot().guns[shot.weaponId]?.index?.type?.lowercase(Locale.ROOT) in categories
                    }
                }
                "ammo" -> ids(obj.list("values")).let { ammo -> ofBullet { it.ammoId in ammo } }
                "regex" -> Regex(obj.string("regex")).let { regex ->
                    when (val match = obj.string("match")) {
                        "gun" -> BulletTarget { regex.matches(it.weaponId.toString()) }
                        "ammo" -> BulletTarget { regex.matches(it.bullet?.ammoId?.toString().orEmpty()) }
                        else -> unknown("match", match)
                    }
                }
                "predicate" -> EntityTest.predicate(obj.obj("predicate") ?: throw JsonParseException("Missing predicate")).let { test -> ofBullet(test::test) }
                "damage" -> ranges(obj.list("values")).let { ranges ->
                    BulletTarget { shot -> shot.bullet != null && ranges.any { shot.damage.toDouble() in it } }
                }
                // 每 tick 移动的距离 × 10（上游的单位）
                "speed" -> ranges(obj.list("values")).let { ranges ->
                    ofBullet { bullet ->
                        val speed = sqrt(bullet.motionX * bullet.motionX + bullet.motionY * bullet.motionY + bullet.motionZ * bullet.motionZ) * 10
                        ranges.any { speed in it }
                    }
                }
                "silenced" -> ofBullet { it.rules?.silenced == true }
                "burst_index" -> index(obj.get("index")) { it.burstIndex }
                "pellet_index" -> index(obj.get("index")) { it.pelletIndex }
                "random_chance" -> obj.float("chance", -1f).let { chance ->
                    if (chance < 0) throw JsonParseException("Missing chance")
                    ofBullet { it.world.rand.nextFloat() < chance }
                }
                else -> unknown("target type", type)
            }
        }

        private fun ofBullet(test: (EntityKineticBullet) -> Boolean): BulletTarget = BulletTarget { shot -> shot.bullet != null && test(shot.bullet) }

        private fun index(json: JsonElement?, value: (BulletRuleState) -> Int): BulletTarget {
            val range = ValueRange.parseBounds(json ?: throw JsonParseException("Missing index"), "index")
            return ofBullet { bullet -> bullet.rules?.let { value(it).toDouble() in range } == true }
        }

        private fun ids(values: List<JsonElement>): Set<ResourceLocation> = values.map { ResourceLocation(it.asText("value")) }.toSet()

        private fun ranges(values: List<JsonElement>): List<ValueRange> = values.map { ValueRange.parse(it.asObject("value")) }
    }
}
