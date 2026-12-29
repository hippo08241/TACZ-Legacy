package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.common.resource.GunCombatData
import com.tacz.legacy.common.resource.GunDataAccessor
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import org.luaj.vm2.LuaValue
import org.luaj.vm2.lib.jse.CoerceJavaToLua

/** 主手枪械的冷却（上游 LivingEntityHeat 与 ModernKineticGunItem#tickHeat）。只在服务端计算，客户端由物品 NBT 同步得到 */
public class LivingEntityHeat(
    private val shooter: EntityLivingBase,
    private val data: ShooterDataHolder,
) {
    public fun tickHeat() {
        if (shooter.world.isRemote) {
            return
        }
        val stack = shooter.heldItemMainhand
        val iGun = stack.item as? IGun ?: return
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(stack)) ?: return
        if (!gunData.hasHeatData || data.heatTimestamp < 0 || runScript(stack, gunData)) {
            return
        }
        coolDown(stack, iGun, gunData, GunTime.nowMillis() - data.heatTimestamp)
    }

    /** 枪械脚本可以用 tick_heat 接管冷却；脚本出错时改用默认冷却，不能让实体 tick 崩溃 */
    private fun runScript(stack: ItemStack, gunData: GunCombatData): Boolean {
        val hook = GunScriptHooks.find(gunData, "tick_heat") ?: return false
        return try {
            hook.call(CoerceJavaToLua.coerce(TACZGunScriptAPI.create(shooter, data, stack, null, null)), LuaValue.valueOf(data.heatTimestamp.toDouble()))
            true
        } catch (e: RuntimeException) {
            GunScriptHooks.report(gunData, "tick_heat", e)
            false
        }
    }

    /** 停火一段时间后开始冷却；过热锁定时要等更久，冷却到 0 才解除锁定 */
    private fun coolDown(stack: ItemStack, iGun: IGun, gunData: GunCombatData, elapsedMs: Long) {
        val locked = iGun.isOverheatLocked(stack)
        val current = iGun.getHeatAmount(stack)
        val delayMs = if (locked) gunData.heatOverHeatTimeMs else gunData.heatCoolingDelayMs
        if (elapsedMs < delayMs || (!locked && current <= 0f)) {
            return
        }
        val heat = current - elapsedMs / 10000f * gunData.heatCoolingMultiplier
        iGun.setHeatAmount(stack, heat.coerceAtLeast(0f))
        if (locked && heat <= 0f) {
            iGun.setOverheatLocked(stack, false)
        }
    }
}
