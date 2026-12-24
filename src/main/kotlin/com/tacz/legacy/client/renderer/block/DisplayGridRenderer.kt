package com.tacz.legacy.client.renderer.block

import com.tacz.legacy.common.block.entity.DisplayGridTileEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.OpenGlHelper
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.client.renderer.block.model.ItemCameraTransforms
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumFacing
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * 展示柜与洞洞板上的物品渲染（上游 GunDisplayCaseRenderer / GunPegboardRenderer + DisplayItemTransforms）。
 * 展示柜和发光洞洞板满亮度显示，普通洞洞板使用方块所在位置的光照。
 */
@SideOnly(Side.CLIENT)
internal class DisplayGridRenderer<T : DisplayGridTileEntity> : TileEntitySpecialRenderer<T>() {
    override fun render(te: T, x: Double, y: Double, z: Double, partialTicks: Float, destroyStage: Int, alpha: Float) {
        var anyItem = false
        for (slot in 0 until te.slotCount) {
            val stack = te.getItem(slot)
            if (stack.isEmpty) {
                continue
            }
            if (!anyItem) {
                anyItem = true
                beginItems(te.isDisplayGlowing)
            }
            renderSlotItem(stack, te.slotFacing(slot), slot % DisplayGridTileEntity.SLOTS_PER_FACE, te.getRotation(slot), x, y, z)
        }
        if (anyItem) {
            endItems()
        }
    }

    private var previousLightX: Float = 0f
    private var previousLightY: Float = 0f

    private fun beginItems(glowing: Boolean) {
        previousLightX = OpenGlHelper.lastBrightnessX
        previousLightY = OpenGlHelper.lastBrightnessY
        if (glowing) {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240f, 240f)
        }
        RenderHelper.enableStandardItemLighting()
    }

    private fun endItems() {
        RenderHelper.disableStandardItemLighting()
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, previousLightX, previousLightY)
    }

    private fun renderSlotItem(stack: ItemStack, facing: EnumFacing, slot: Int, rotation: Int, x: Double, y: Double, z: Double) {
        val grid = DisplayGridTileEntity.GRID_SIZE
        val row = slot / grid
        val col = slot % grid
        val localX = (col + 0.5) / grid - 0.5
        val localY = (row + 0.5) / grid - 0.5
        GlStateManager.pushMatrix()
        GlStateManager.translate(x + 0.5, y + 0.5, z + 0.5)
        GlStateManager.rotate(180.0f - facing.horizontalIndex * 90.0f, 0f, 1f, 0f)
        GlStateManager.translate(localX, localY, ITEM_OFFSET)
        GlStateManager.rotate(rotation * 45.0f, 0f, 0f, 1f)
        GlStateManager.scale(0.5f, 0.5f, 0.5f)
        Minecraft.getMinecraft().renderItem.renderItem(stack, ItemCameraTransforms.TransformType.FIXED)
        GlStateManager.popMatrix()
    }

    // 展示柜/洞洞板可能连成一大面墙，离开视野边缘时也要继续渲染
    override fun isGlobalRenderer(te: T): Boolean = true

    private companion object {
        /** 物品贴近背板：0.4375 - 背板厚度 3/16 */
        const val ITEM_OFFSET: Double = 0.4375 - 3.0 / 16.0
    }
}
