package com.tacz.legacy.integration.lumenized

import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.OpenGlHelper
import net.minecraftforge.client.event.RenderWorldLastEvent
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import org.lwjgl.opengl.GL13

/**
 * Lumenized / GregTech 的 `BloomEffect.renderUnreal` 结束时会解绑纹理，但把 2~4 号纹理单元的固定管线贴图留在打开状态。
 *
 * 单独使用时没有影响；Celeritas 绘制地形时会把自己的天空纹理绑在 4 号单元上，
 * 于是之后所有固定管线绘制都会乘上那张纹理，透明度接近 0，被透明度测试丢弃：实体和方块实体全部消失。
 * 不改动那两个模组，只在世界绘制结束后（以及我们自己调用泛光之后）把这些单元关掉。
 */
internal object LumenizedTextureUnits {
    /** 0 号是普通贴图，1 号是光照贴图 */
    private const val FIRST_EXTRA_UNIT = 2

    /** 原版 GlStateManager 只跟踪 8 个单元 */
    private const val UNIT_COUNT = 8

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun onRenderWorldLast(@Suppress("UNUSED_PARAMETER") event: RenderWorldLastEvent) {
        disableExtraUnits()
    }

    fun disableExtraUnits() {
        for (unit in FIRST_EXTRA_UNIT until UNIT_COUNT) {
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE0 + unit)
            GlStateManager.disableTexture2D()
        }
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit)
    }
}
