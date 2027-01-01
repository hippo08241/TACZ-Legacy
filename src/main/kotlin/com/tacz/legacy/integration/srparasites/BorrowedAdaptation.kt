package com.tacz.legacy.integration.srparasites

/**
 * 让寄生体在一次伤害里把 [name] 的适应当作 [aliases] 的适应来使用：
 * 创建时把 [aliases] 原有的项目改名收起来，再用它们的名称各放一份 [name] 的点数；
 * [giveBack] 时取各份中最高的点数（期间可能学到了新的）写回 [name]，并恢复原有的项目。
 *
 * [names] 与 [points] 是寄生体自己的两个列表，下标一一对应。
 */
internal class BorrowedAdaptation(
    private val names: MutableList<String>,
    private val points: MutableList<Int>,
    private val name: String,
    private val aliases: Set<String>,
) {
    private var active: Boolean = aliases.isNotEmpty() && names.size == points.size

    init {
        if (active) {
            aliases.forEach { rename(it, PARKED + it) }
            val own = names.indexOf(name)
            // 还没有适应时不放任何东西，让它自己决定能否再记一种伤害
            if (own >= 0) {
                aliases.forEach {
                    names += it
                    points += points[own]
                }
            }
        }
    }

    fun giveBack() {
        if (!active) {
            return
        }
        active = false
        var learned = -1
        for (alias in aliases) {
            val index = names.indexOf(alias)
            if (index >= 0) {
                learned = maxOf(learned, points[index])
                names.removeAt(index)
                points.removeAt(index)
            }
            rename(PARKED + alias, alias)
        }
        val own = names.indexOf(name)
        if (own >= 0) {
            points[own] = maxOf(learned, points[own])
        } else if (learned >= 0) {
            names += name
            points += learned
        }
    }

    private fun rename(from: String, to: String) {
        val index = names.indexOf(from)
        if (index >= 0) {
            names[index] = to
        }
    }

    private companion object {
        const val PARKED: String = "tacz_parked_"
    }
}
