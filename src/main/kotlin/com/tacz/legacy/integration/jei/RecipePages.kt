package com.tacz.legacy.integration.jei

import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound

/**
 * 一个分类里注册过的全部页面。
 * JEI 不能真正删除配方，隐藏的页面会一直占用内存，所以内容相同的页面只注册一次，枪包变化后只切换显示与隐藏。
 */
internal class RecipePages<T : Any> {
    private val registered = HashMap<Any, T>()
    private var shown: Set<Any> = emptySet()

    /** 换成 [pages] 里的页面，键代表页面的内容。JEI 启动时只会用到 [add] */
    fun show(pages: Map<Any, T>, add: (T) -> Unit, hide: (T) -> Unit = {}, unhide: (T) -> Unit = {}) {
        for (key in shown) {
            if (key !in pages) {
                hide(registered.getValue(key))
            }
        }
        for ((key, page) in pages) {
            val known = registered.putIfAbsent(key, page)
            when {
                known == null -> add(page)
                key !in shown -> unhide(known)
            }
        }
        shown = pages.keys.toHashSet()
    }
}

/** 可以比较内容的物品（ItemStack 本身只比较引用） */
internal fun contentOf(stack: ItemStack): Any = stack.writeToNBT(NBTTagCompound())
