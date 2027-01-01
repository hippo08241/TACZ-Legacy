package com.tacz.legacy.addon.durability

import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.GunPropertyCache
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.ResourceLocation
import net.minecraftforge.common.MinecraftForge

/**
 * 附加内容：枪和配件的耐久（对应 1.20.1 的 TACZ: Durability）。代码和数据格式的解释都是自己写的，只有规则与数值相同。
 *
 * 损耗保存在物品 NBT 的 `Damage` 里，而不是 1.12 的元数据：同一把枪的元数据始终是 0，关掉附加内容后不影响堆叠、配方和模型。
 * 没有启用时所有入口都直接返回原来的结果。
 */
internal object GunDurability {
    private const val DAMAGE_TAG: String = "Damage"
    private const val JAMMED_TAG: String = "Jammed"

    private val ATTACHMENT_TYPES: List<AttachmentType> = AttachmentType.values().filter { it != AttachmentType.NONE }

    val enabled: Boolean
        get() = LegacyConfigManager.addons.durability.enabled

    val tableEnchantability: Int
        get() = LegacyConfigManager.addons.durability.tableEnchantability

    fun init(): Unit = MinecraftForge.EVENT_BUS.register(DurabilityEvents)

    /** 没有启用，或这个物品没有耐久时为 null */
    fun profile(stack: ItemStack): DurabilityProfile? {
        if (!enabled || !stack.hasTagCompound()) {
            return null
        }
        return when (val item = stack.item) {
            is IGun -> DurabilityProfiles.ofGun(item.getGunId(stack))
            is IAttachment -> DurabilityProfiles.ofAttachment(item.getAttachmentId(stack))
            else -> null
        }
    }

    fun damage(tag: NBTTagCompound?): Int = tag?.getInteger(DAMAGE_TAG)?.coerceAtLeast(0) ?: 0

    fun damage(stack: ItemStack): Int = damage(stack.tagCompound)

    /** 不会超过最大值：1.12 的 damageItem 会把超过最大值的物品直接销毁 */
    fun setDamage(tag: NBTTagCompound, damage: Int, profile: DurabilityProfile) {
        val value = damage.coerceIn(0, profile.maxDurability)
        if (value == 0) tag.removeTag(DAMAGE_TAG) else tag.setInteger(DAMAGE_TAG, value)
    }

    fun setDamage(stack: ItemStack, damage: Int, profile: DurabilityProfile): Unit =
        setDamage(stack.tagCompound ?: NBTTagCompound().also(stack::setTagCompound), damage, profile)

    /** 剩余耐久的比例，0–1 */
    fun remaining(tag: NBTTagCompound?, profile: DurabilityProfile): Float =
        1f - (damage(tag).toFloat() / profile.maxDurability).coerceIn(0f, 1f)

    fun isJammed(gun: ItemStack): Boolean = gun.tagCompound?.getBoolean(JAMMED_TAG) == true

    fun setJammed(gun: ItemStack, jammed: Boolean) {
        val tag = gun.tagCompound ?: return
        if (jammed) tag.setBoolean(JAMMED_TAG, true) else tag.removeTag(JAMMED_TAG)
    }

    enum class Blocked { JAMMED, BROKEN }

    /** 这把枪现在打不出去的原因 */
    fun blocked(gun: ItemStack): Blocked? {
        val profile = profile(gun) ?: return null
        return when {
            profile.jam && isJammed(gun) -> Blocked.JAMMED
            !profile.fireOnZero && damage(gun) >= profile.maxDurability -> Blocked.BROKEN
            else -> null
        }
    }

    /** 装在枪上、有耐久的配件。NBT 是枪里的原件，改了直接生效 */
    fun forEachAttachment(gun: ItemStack, iGun: IGun, action: (AttachmentType, NBTTagCompound, DurabilityProfile) -> Unit) {
        for (type in ATTACHMENT_TYPES) {
            val tag = iGun.getAttachmentTag(gun, type) ?: continue
            val id = iGun.getAttachmentId(gun, type).takeIf { it != DefaultAssets.EMPTY_ATTACHMENT_ID } ?: continue
            DurabilityProfiles.ofAttachment(id)?.let { action(type, tag, it) }
        }
    }

    /** 各项数值剩下的比例，枪和所有配件的相乘；下标是 [WornStat] 的序号。没有损失时为 null */
    private fun factors(gun: ItemStack, iGun: IGun, gunId: ResourceLocation): FloatArray? {
        var factors: FloatArray? = null
        fun apply(tag: NBTTagCompound?, profile: DurabilityProfile) {
            if (damage(tag) == 0) return
            val remaining = remaining(tag, profile)
            for (reduction in profile.stats) {
                val factor = reduction.factor(remaining)
                if (factor >= 1f) continue
                val result = factors ?: FloatArray(WornStat.values().size) { 1f }.also { factors = it }
                reduction.stats.forEach { result[it.ordinal] *= factor }
            }
        }
        DurabilityProfiles.ofGun(gunId)?.let { apply(gun.tagCompound, it) }
        forEachAttachment(gun, iGun) { _, tag, profile -> apply(tag, profile) }
        return factors
    }

    /** 把磨损算进枪的数值 */
    fun applyWear(props: GunPropertyCache, gun: ItemStack, iGun: IGun, gunId: ResourceLocation): GunPropertyCache {
        if (!enabled) {
            return props
        }
        val factors = factors(gun, iGun, gunId) ?: return props
        fun of(stat: WornStat): Float = factors[stat.ordinal]
        // 开镜时间和散布是越小越好，所以用除法；完全损失时按 5% 计算，避免除以 0
        fun divisor(stat: WornStat): Float = of(stat).coerceAtLeast(MIN_DIVISOR)
        return props.copy(
            rpm = Math.round(props.rpm * of(WornStat.RPM)),
            aimTimeS = props.aimTimeS / divisor(WornStat.ADS),
            ammoSpeed = props.ammoSpeed * of(WornStat.AMMO_SPEED),
            damage = of(WornStat.DAMAGE).let { factor ->
                if (factor >= 1f) props.damage else props.damage.map { it.copy(distance = it.distance * factor, damage = it.damage * factor) }
            },
            effectiveRange = props.effectiveRange * of(WornStat.EFFECTIVE_RANGE),
            armorIgnore = props.armorIgnore * of(WornStat.ARMOR_IGNORE),
            headShotMultiplier = props.headShotMultiplier * of(WornStat.HEAD_SHOT),
            knockback = props.knockback * of(WornStat.KNOCKBACK),
            pierce = Math.round(props.pierce * of(WornStat.PIERCE)),
            inaccuracy = divisor(WornStat.INACCURACY).let { divisor ->
                if (divisor >= 1f) props.inaccuracy else props.inaccuracy.mapValues { it.value / divisor }
            },
            weight = props.weight * of(WornStat.WEIGHT),
            moveSpeed = of(WornStat.MOVE_SPEED).let { factor ->
                if (factor >= 1f) props.moveSpeed else GunPropertyCache.MoveSpeedValues(
                    props.moveSpeed.base * factor, props.moveSpeed.aim * factor, props.moveSpeed.reload * factor,
                )
            },
        )
    }

    /**
     * 后坐力的倍率。上游把后坐力的默认值乘以剩下的比例，但 TACZ 计算后坐力时不用那个默认值，所以实际没有任何变化；
     * 这里按“磨损让数值变差”处理：损失多少，后坐力就增加多少。
     */
    fun recoilMultiplier(gun: ItemStack, iGun: IGun): Float {
        if (!enabled) {
            return 1f
        }
        return 2f - (factors(gun, iGun, iGun.getGunId(gun))?.get(WornStat.RECOIL.ordinal) ?: 1f)
    }

    private const val MIN_DIVISOR: Float = 0.05f
}
