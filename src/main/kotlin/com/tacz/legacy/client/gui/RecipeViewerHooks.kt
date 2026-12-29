package com.tacz.legacy.client.gui

/** 配方查看模组（JEI / HEI）的挂接点；没有安装时没有监听者，也不会加载相关的类 */
internal object RecipeViewerHooks {
    /** 枪包重载或收到服务器的枪包数据后，制作台配方可能已改变 */
    var onRecipesChanged: (() -> Unit)? = null
}
