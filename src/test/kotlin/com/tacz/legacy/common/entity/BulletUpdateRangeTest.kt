package com.tacz.legacy.common.entity

import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.init.Bootstrap
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/** 世界只更新周围 32 格的区块都已加载的实体；子弹飞出这个范围后不会再更新，必须移除。 */
class BulletUpdateRangeTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    /** 只加载了 -6..6 的区块（X、Z 从 -96 到 111） */
    private val world = object : TestWorld() {
        override fun isChunkLoaded(x: Int, z: Int, allowEmpty: Boolean): Boolean = x in -6..6 && z in -6..6
    }

    private fun canKeepUpdatingAt(x: Double, y: Double, z: Double): Boolean =
        EntityKineticBullet.canKeepUpdating(world, EntityKineticBullet(world).apply { setPosition(x, y, z) })

    @Test
    fun `bullets inside the loaded area keep flying`() {
        assertTrue(canKeepUpdatingAt(0.0, 64.0, 0.0))
        assertTrue(canKeepUpdatingAt(79.0, 64.0, -64.0))
    }

    @Test
    fun `height outside the world does not matter`() {
        assertTrue(canKeepUpdatingAt(0.0, 400.0, 0.0))
        assertTrue(canKeepUpdatingAt(0.0, -20.0, 0.0))
    }

    @Test
    fun `bullets near the edge of the loaded area are removed`() {
        assertFalse(canKeepUpdatingAt(80.0, 64.0, 0.0))
        assertFalse(canKeepUpdatingAt(0.0, 64.0, -65.0))
    }
}
