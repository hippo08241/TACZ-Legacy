package com.tacz.legacy.integration

import com.tacz.legacy.TACZLegacy
import net.minecraftforge.fml.common.Loader

/**
 * 可选模组的连接入口：没有安装时什么都不做，也不会加载引用对方类的代码。
 * 装了接口不同的版本时（缺少类或方法）停用这一项并只警告一次，不影响游戏。
 *
 * 引用对方类的代码必须写在单独的类里，只能通过 [call] 调用。
 */
internal class OptionalIntegration(private val modId: String, isLoaded: () -> Boolean = { Loader.isModLoaded(modId) }) {
    private val loaded: Boolean by lazy(isLoaded)
    private var incompatible: Boolean = false

    fun <T> call(default: T, block: () -> T): T {
        if (!loaded || incompatible) {
            return default
        }
        return try {
            block()
        } catch (e: LinkageError) {
            incompatible = true
            TACZLegacy.logger.warn("Installed version of {} is not supported; TACZ integration with it is disabled", modId, e)
            default
        }
    }

    fun run(block: () -> Unit): Unit = call(Unit, block)
}
