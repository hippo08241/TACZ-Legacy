package com.tacz.legacy.client.foundation.compat

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.foundation.FocusedSmokeRuntime
import net.minecraft.client.Minecraft
import net.minecraft.entity.player.EntityPlayerMP

/**
 * 与其他模组一起运行时的检查：`-Dtacz.focusedSmoke.compat=mouse,materials,hurt,combat`，按顺序执行后输出 COMPAT_DONE。
 * 只记录结果，不依赖任何模组；同一场景分别在有、没有某个模组时运行，再比较日志。
 */
internal object CompatSuite {
    /** 执行 [run] 之后等待 [waitMs] 再进行下一步 */
    class Action(val waitMs: Long, val run: () -> Unit)

    private val names: List<String> = System.getProperty("tacz.focusedSmoke.compat").orEmpty().split(',').filter(String::isNotBlank)

    /** 只运行这里的场景，跳过平时的射击与换弹流程 */
    val standalone: Boolean = names.isNotEmpty() && java.lang.Boolean.getBoolean("tacz.focusedSmoke.compatOnly")
    private var actions: List<Action>? = null
    private var index = 0
    private var nextAt = 0L

    /** 全部完成之前返回 true，其他场景要等它结束 */
    fun tick(): Boolean {
        if (names.isEmpty()) {
            return false
        }
        val queue = actions ?: names.flatMap(::actionsOf).also { actions = it }
        if (index > queue.size || System.currentTimeMillis() < nextAt) {
            return index <= queue.size
        }
        if (index == queue.size) {
            index++
            log("COMPAT_DONE")
            return false
        }
        val action = queue[index++]
        runCatching(action.run).onFailure { TACZLegacy.logger.error("[FocusedSmoke] COMPAT_STEP_FAIL {}", index, it) }
        nextAt = System.currentTimeMillis() + action.waitMs
        return true
    }

    private fun actionsOf(name: String): List<Action> = when (name) {
        "mouse" -> MouseScene.actions()
        "materials" -> MaterialScene.actions()
        "hurt" -> HurtScene.actions()
        "combat" -> CombatScene.actions()
        else -> error("unknown compat scene $name")
    }

    fun log(message: String): Unit = TACZLegacy.logger.info("[FocusedSmoke] {}", message)

    fun server(block: (EntityPlayerMP) -> Unit) {
        val server = Minecraft.getMinecraft().integratedServer ?: return
        server.addScheduledTask {
            runCatching { block(server.playerList.players.first()) }.onFailure { TACZLegacy.logger.error("[FocusedSmoke] COMPAT_STEP_FAIL server", it) }
        }
    }

    fun setAim(active: Boolean): Unit = FocusedSmokeRuntime.setForcedAimActive(active)
}
