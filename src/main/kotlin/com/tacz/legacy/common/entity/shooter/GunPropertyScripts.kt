package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.resource.GunDataAccessor
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import org.luaj.vm2.LuaValue
import org.luaj.vm2.lib.jse.CoerceJavaToLua
import org.luaj.vm2.lib.jse.CoerceLuaToJava

/**
 * 枪械脚本的 `modify_property(api, id, value)`：射击和命中时修改某一项数值（上游 IGun.modifyProperty）。
 *
 * 返回值按原来的类型转换，与上游相同，没有返回值等于 0 或 false，所以脚本要把不修改的值原样返回。脚本出错时用原来的值。
 *
 * 上游还会在配件变化时调用 `modify_cached_property`，但不使用它的返回值，所以没有效果；这里不调用。
 */
internal object GunPropertyScripts {
    private const val HOOK: String = "modify_property"

    internal const val AMMO_SPEED: String = "ammo_speed"
    internal const val ARMOR_IGNORE: String = "armor_ignore"
    internal const val DAMAGE: String = "damage"
    internal const val EFFECTIVE_RANGE: String = "effective_range"
    internal const val HEAD_SHOT: String = "head_shot"
    internal const val INACCURACY: String = "inaccuracy"
    internal const val KNOCKBACK: String = "knockback"
    internal const val PIERCE: String = "pierce"

    // 只能由脚本修改、不在配件数值里的项目（上游 GunProperties.RuntimeOnly）
    internal const val MAX_HEAT: String = "max_heat"
    internal const val BULLET_AMOUNT: String = "bullet_amount"
    internal const val BURST_COUNT: String = "burst_count"
    internal const val BURST_SHOOT_INTERVAL: String = "burst_shoot_interval"
    internal const val BULLET_LIFE: String = "bullet_life"
    internal const val BULLET_GRAVITY: String = "bullet_gravity"
    internal const val BULLET_FRICTION: String = "bullet_friction"
    internal const val SOUND_DISTANCE: String = "sound_distance"
    internal const val IGNITE_ENTITY: String = "ignite_entity"
    internal const val IGNITE_ENTITY_TIME: String = "ignite_entity_time"
    internal const val IGNITE_BLOCK: String = "ignite_block"
    internal const val EXPLODE_ENABLED: String = "explode_enabled"
    internal const val EXPLOSION_DAMAGE: String = "explosion_damage"
    internal const val EXPLOSION_RADIUS: String = "explosion_radius"
    internal const val EXPLOSION_KNOCKBACK: String = "explosion_knockback"
    internal const val EXPLOSION_DESTROYS_BLOCK: String = "explosion_destroys_block"
    internal const val EXPLOSION_DELAY: String = "explosion_delay"

    internal fun <T : Any> modify(dataHolder: ShooterDataHolder, gunStack: ItemStack, shooter: EntityLivingBase, id: String, original: T): T {
        val iGun = gunStack.item as? IGun ?: return original
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(gunStack)) ?: return original
        val function = GunScriptHooks.find(gunData, HOOK) ?: return original
        return GunScriptHooks.run(gunData, HOOK, { original }) {
            val api = CoerceJavaToLua.coerce(TACZGunScriptAPI.create(shooter, dataHolder, gunStack))
            convert(function.call(api, LuaValue.valueOf(id), CoerceJavaToLua.coerce(original)), original)
        }
    }

    internal fun <T : Any> convert(value: LuaValue, original: T): T {
        val type = original.javaClass
        return CoerceLuaToJava.coerce(value, type)?.let(type::cast) ?: original
    }
}
