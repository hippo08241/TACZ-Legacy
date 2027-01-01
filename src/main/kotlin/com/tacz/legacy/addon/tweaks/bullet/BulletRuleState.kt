package com.tacz.legacy.addon.tweaks.bullet

import com.tacz.legacy.addon.tweaks.Tweaks
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.util.math.Vec3d
import net.minecraft.world.World

/** 服务端每颗子弹的附加状态，只在启用附加内容时存在 */
internal class BulletRuleState private constructor() {
    /** 扣一次扳机打出的第几发，以及这一发里的第几颗弹丸，都从 0 开始 */
    var burstIndex: Int = 0
    var pelletIndex: Int = 0

    /** 使用消音的枪声 */
    var silenced: Boolean = false

    /** 已经用掉的穿透次数，方块和实体分开计算 */
    var piercedBlocks: Int = 0
    var piercedEntities: Int = 0

    /** 本 tick 飞到了哪里：命中点，没有命中时为终点 */
    var position: Vec3d = Vec3d.ZERO

    /** 被打中过的玩家，不再听到掠过的声音 */
    val hitPlayers: MutableSet<EntityPlayerMP> = HashSet()

    private val damageModifiers = ArrayList<DamageModifier>()

    fun addDamageModifier(modifier: DamageModifier) {
        damageModifiers += modifier
    }

    /** 只在 [action] 期间有效的伤害变化 */
    inline fun withDamageModifier(modifier: DamageModifier, action: () -> Unit) {
        addDamageModifier(modifier)
        try {
            action()
        } finally {
            removeDamageModifier(modifier)
        }
    }

    fun removeDamageModifier(modifier: DamageModifier) {
        damageModifiers.remove(modifier)
    }

    /** 修改距离伤害表里的伤害，在霰弹分摊之前 */
    fun modify(damage: Float): Float = damageModifiers.fold(damage) { value, modifier -> modifier.apply(value) }.coerceAtLeast(0f)

    companion object {
        /** 客户端，或没有启用附加内容时为 null */
        fun create(world: World): BulletRuleState? = if (!world.isRemote && Tweaks.config != null) BulletRuleState() else null
    }
}
