package com.tacz.legacy.command

import com.tacz.legacy.common.config.ServerToggleKey
import com.tacz.legacy.common.entity.shooter.LivingEntityMelee
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Vec3d
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaczServerCommandTest {
    @Test
    fun `config accepts the original names and the older port names`() {
        assertEquals(ServerToggleKey.DEFAULT_TABLE_LIMIT, TaczServerCommand.findToggle("defaultTableLimit"))
        assertEquals(ServerToggleKey.SERVER_SHOOT_NETWORK_CHECK, TaczServerCommand.findToggle("server_shoot_network_check"))
        assertEquals(ServerToggleKey.SERVER_SHOOT_COOLDOWN_CHECK, TaczServerCommand.findToggle("servershootcooldowncheck"))
        assertNull(TaczServerCommand.findToggle("somethingElse"))
    }

    @Test
    fun `pegboards fill rows of 32 upwards`() {
        val positions = PegboardStressCommand.positions(BlockPos(10, 5, 0), EnumFacing.WEST, 34)
        assertEquals(34, positions.toSet().size)
        assertEquals(BlockPos(10, 5, 0), positions.first())
        assertEquals(BlockPos(10 - 31, 5, 0), positions[31])
        assertEquals(BlockPos(9, 6, 0), positions.last())
    }

    @Test
    fun `the melee range display stays inside the cone that deals damage`() {
        val eye = Vec3d(0.0, 1.62, 0.0)
        val look = Vec3d(0.0, 0.0, 1.0)
        val points = LivingEntityMelee.meleeRangePoints(eye, look, 4.0, 60f)
        assertTrue(points.isNotEmpty())
        points.forEach { point ->
            assertTrue("$point", LivingEntityMelee.isInMeleeCone(eye, look, 4.0, point, 60f))
        }
        assertTrue("straight ahead", points.any { it.z == 1.5 && it.x == 0.0 })
        assertEquals(emptyList<Vec3d>(), LivingEntityMelee.meleeRangePoints(eye, look, 0.2, 60f))
    }
}
