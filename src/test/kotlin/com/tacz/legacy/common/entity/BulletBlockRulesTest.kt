package com.tacz.legacy.common.entity

import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.block.state.IBlockState
import net.minecraft.init.Blocks
import net.minecraft.init.Bootstrap
import net.minecraft.item.EnumDyeColor
import net.minecraft.block.BlockStainedGlass
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.math.Vec3d
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/** DestroyBlocks / PassThroughBlocks 与子弹方块射线，与上游 AmmoBlockConfigRead / BlockRayTrace 一致。 */
class BulletBlockRulesTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    private class BlockWorld(private val blocks: Map<BlockPos, IBlockState>) : TestWorld() {
        override fun getBlockState(pos: BlockPos): IBlockState = blocks[pos] ?: Blocks.AIR.defaultState
    }

    @Test
    fun `default destroy list is glass and glass panes but not leaves`() {
        assertTrue(BulletBlockRules.canDestroy(Blocks.GLASS.defaultState))
        assertTrue(BulletBlockRules.canDestroy(Blocks.STAINED_GLASS.defaultState.withProperty(BlockStainedGlass.COLOR, EnumDyeColor.RED)))
        assertTrue(BulletBlockRules.canDestroy(Blocks.GLASS_PANE.defaultState))
        assertTrue(BulletBlockRules.canDestroy(Blocks.STAINED_GLASS_PANE.defaultState))
        // 原来树叶也会被打碎
        assertFalse(BulletBlockRules.canDestroy(Blocks.LEAVES.defaultState))
        assertFalse(BulletBlockRules.canDestroy(Blocks.STONE.defaultState))
    }

    @Test
    fun `block ids and ore names can be configured`() {
        val config = LegacyConfigManager.common
        val previous = config.destroyBlocks
        try {
            config.destroyBlocks = listOf("minecraft:leaves", "#logWood", "minecraft:not_a_block")
            assertTrue(BulletBlockRules.canDestroy(Blocks.LEAVES.defaultState))
            assertTrue(BulletBlockRules.canDestroy(Blocks.LOG.defaultState))
            assertFalse(BulletBlockRules.canDestroy(Blocks.GLASS.defaultState))
        } finally {
            config.destroyBlocks = previous
        }
    }

    @Test
    fun `bullets pass through configured blocks`() {
        val world = BlockWorld(
            mapOf(
                BlockPos(5, 64, 0) to Blocks.GLASS.defaultState,
                BlockPos(8, 64, 0) to Blocks.STONE.defaultState,
            ),
        )
        val start = Vec3d(0.5, 64.5, 0.5)
        val end = Vec3d(10.5, 64.5, 0.5)
        val config = LegacyConfigManager.common
        val previous = config.passThroughBlocks
        try {
            config.passThroughBlocks = emptyList()
            val glassHit = BulletBlockRayTrace.rayTraceBlocks(world, start, end)
            assertEquals(RayTraceResult.Type.BLOCK, glassHit!!.typeOfHit)
            assertEquals(BlockPos(5, 64, 0), glassHit.blockPos)
            assertEquals(5.0, glassHit.hitVec.x, 1e-9)

            config.passThroughBlocks = listOf("#blockGlass")
            assertEquals(BlockPos(8, 64, 0), BulletBlockRayTrace.rayTraceBlocks(world, start, end)!!.blockPos)

            // 没有碰撞箱的方块（花）不挡子弹
            val open = BlockWorld(mapOf(BlockPos(3, 64, 0) to Blocks.RED_FLOWER.defaultState))
            assertNull(BulletBlockRayTrace.rayTraceBlocks(open, start, end))
        } finally {
            config.passThroughBlocks = previous
        }
    }
}
