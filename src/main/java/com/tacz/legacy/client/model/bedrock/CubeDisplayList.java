package com.tacz.legacy.client.model.bedrock;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.opengl.GL11;

import java.util.List;

/**
 * 一个骨骼的方块：第一次绘制时编译成显示列表（与原版 ModelRenderer 相同），之后每帧只调用列表。
 * 重新读取枪包时由 {@link #releaseAll} 统一释放；仍在使用的模型（模组自带的模型）下次绘制时重新编译。
 */
final class CubeDisplayList {
    private static final IntArrayList ALLOCATED = new IntArrayList();
    private static int generation;

    private int list;
    private int listGeneration = -1;

    void draw(List<BedrockCube> cubes) {
        if (listGeneration != generation) {
            // 其他模组可能正在把物品编译成自己的列表；列表不能嵌套，这时直接绘制
            if (GL11.glGetInteger(GL11.GL_LIST_INDEX) != 0) {
                drawImmediately(cubes);
                return;
            }
            compile(cubes);
        }
        GlStateManager.callList(list);
    }

    private void compile(List<BedrockCube> cubes) {
        list = GLAllocation.generateDisplayLists(1);
        ALLOCATED.add(list);
        listGeneration = generation;
        GlStateManager.glNewList(list, GL11.GL_COMPILE);
        drawImmediately(cubes);
        GlStateManager.glEndList();
    }

    private static void drawImmediately(List<BedrockCube> cubes) {
        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.getBuffer();
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_NORMAL);
        for (BedrockCube cube : cubes) {
            cube.compile(buffer);
        }
        tessellator.draw();
    }

    static void releaseAll() {
        for (int i = 0; i < ALLOCATED.size(); i++) {
            GLAllocation.deleteDisplayLists(ALLOCATED.getInt(i), 1);
        }
        ALLOCATED.clear();
        generation++;
    }
}
