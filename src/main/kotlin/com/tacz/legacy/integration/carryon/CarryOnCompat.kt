package com.tacz.legacy.integration.carryon

import com.tacz.legacy.TACZLegacy
import net.minecraftforge.fml.common.Loader
import net.minecraftforge.fml.common.event.FMLInterModComms
import net.minecraftforge.fml.common.registry.ForgeRegistries

/** Carry On：不允许把本模组的方块抱起来（上游 compat/carryon/BlackList）。工作台占多格，抱走会留下残缺的方块 */
internal object CarryOnCompat {
    private const val MOD_ID: String = "carryon"

    /** 模组间消息要在 postInit 之前发送 */
    fun init() {
        if (!Loader.isModLoaded(MOD_ID)) {
            return
        }
        ForgeRegistries.BLOCKS.keys.filter { it.namespace == TACZLegacy.MOD_ID }
            .forEach { FMLInterModComms.sendMessage(MOD_ID, "blacklistBlock", it.toString()) }
    }
}
