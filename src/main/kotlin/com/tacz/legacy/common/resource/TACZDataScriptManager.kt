package com.tacz.legacy.common.resource

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.entity.ReloadState
import com.tacz.legacy.api.item.gun.FireMode
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.FMLCommonHandler
import net.minecraftforge.fml.relauncher.Side
import org.luaj.vm2.Globals
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaValue
import java.util.EnumMap
import java.util.Optional

/**
 * 枪械数据脚本的加载与缓存（上游 CommonAssetsManager.scriptManager）。
 * 单人游戏里客户端预测与服务端在两个线程上运行同样的脚本，两边各用一个运行环境，互不影响脚本里的状态。
 */
internal object TACZDataScriptManager {
    private class Scripts(val snapshot: TACZRuntimeSnapshot) {
        val loader = GunPackScriptLoader(snapshot.dataScripts, ::installConstants)
        val tables = HashMap<ResourceLocation, Optional<LuaTable>>()
    }

    private val scriptsBySide = EnumMap<Side, Scripts>(Side::class.java)

    @Synchronized
    fun getScript(scriptId: ResourceLocation): LuaTable? {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val side = FMLCommonHandler.instance().effectiveSide
        // 换了数据（重载、多人同步、断开连接）就重新加载
        val scripts = scriptsBySide[side]?.takeIf { it.snapshot === snapshot } ?: Scripts(snapshot).also { scriptsBySide[side] = it }
        return scripts.tables.getOrPut(scriptId) { Optional.ofNullable(load(scripts.loader, scriptId)) }.orElse(null)
    }

    private fun load(loader: GunPackScriptLoader, scriptId: ResourceLocation): LuaTable? = try {
        loader.load(scriptId)
    } catch (error: LuaError) {
        TACZLegacy.logger.warn("[GunPackRuntime] Failed to load script {}: {}", scriptId, error.message)
        null
    }

    /** 脚本里可以直接使用的常量：ReloadState.StateType 与 FireMode */
    private fun installConstants(globals: Globals) {
        ReloadState.StateType.entries.forEach { globals.set(it.name, LuaValue.valueOf(it.ordinal)) }
        FireMode.entries.forEach { globals.set(it.name, LuaValue.valueOf(it.ordinal)) }
    }
}
