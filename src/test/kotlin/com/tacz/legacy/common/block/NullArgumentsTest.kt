package com.tacz.legacy.common.block

import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.block.Block
import net.minecraft.block.ITileEntityProvider
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.init.Bootstrap
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.RayTraceResult
import net.minecraft.world.IBlockAccess
import net.minecraft.world.World
import org.junit.Assert.assertNotNull
import org.junit.BeforeClass
import org.junit.Test

/** 다른 모드(자바)는 모르는 값을 null로 넘긴다. 쓰지 않는 값이면 문제가 없어야 한다 (build.gradle.kts의 -Xno-param-assertions) */
class NullArgumentsTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    @Test
    fun `tile entities can be created without a world`() {
        val create = ITileEntityProvider::class.java.getMethod("createNewTileEntity", World::class.java, Int::class.javaPrimitiveType)
        for (block in listOf(LegacyBlocks.GUN_PEGBOARD, LegacyBlocks.AMMO_STORAGE, LegacyBlocks.GUN_SMITH_TABLE)) {
            assertNotNull(block.toString(), create.invoke(block, null, 0))
        }
    }

    @Test
    fun `bounding boxes and picked items do not need a world or a player`() {
        val box = Block::class.java.getMethod("getBoundingBox", IBlockState::class.java, IBlockAccess::class.java, BlockPos::class.java)
        assertNotNull(box.invoke(LegacyBlocks.TARGET, LegacyBlocks.TARGET.defaultState, null, null))
        val pick = Block::class.java.getMethod("getPickBlock", IBlockState::class.java, RayTraceResult::class.java, World::class.java, BlockPos::class.java, EntityPlayer::class.java)
        assertNotNull(pick.invoke(LegacyBlocks.TARGET, LegacyBlocks.TARGET.defaultState, null, TestWorld(), BlockPos.ORIGIN, null))
    }
}
