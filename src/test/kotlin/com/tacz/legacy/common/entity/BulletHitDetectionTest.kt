package com.tacz.legacy.common.entity

import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.testsupport.TestPlayer
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.entity.item.EntityItemFrame
import net.minecraft.entity.passive.EntityPig
import net.minecraft.init.Bootstrap
import net.minecraft.util.math.Vec3d
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/** 命中箱、爆头与命中过滤，与上游 HitboxHelper / EntityUtil 一致。 */
class BulletHitDetectionTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    @Test
    fun `stationary entities use their real bounding box`() {
        val pig = EntityPig(TestWorld())
        pig.setPosition(10.0, 64.0, 10.0)
        pig.lastTickPosX = pig.posX
        pig.lastTickPosY = pig.posY
        pig.lastTickPosZ = pig.posZ
        val box = BulletHitboxHelper.fixedBoundingBox(pig, null)
        // 原来四周各放大 0.3
        assertEquals(pig.entityBoundingBox, box)
    }

    @Test
    fun `moving entities are expanded by their motion and shifted back five ticks`() {
        val pig = EntityPig(TestWorld())
        pig.setPosition(10.0, 64.0, 10.0)
        pig.lastTickPosX = 9.8
        pig.lastTickPosY = 64.0
        pig.lastTickPosZ = 10.0
        val real = pig.entityBoundingBox
        val box = BulletHitboxHelper.fixedBoundingBox(pig, null)
        // 位移 0.2：先向 +x 扩展 0.2，再整体向 -x 偏移 1.0
        assertEquals(real.minX - 1.0, box.minX, 1e-9)
        assertEquals(real.maxX + 0.2 - 1.0, box.maxX, 1e-9)
        assertEquals(real.minY, box.minY, 1e-9)
    }

    @Test
    fun `standing players are a little taller`() {
        val player = TestPlayer(TestWorld())
        player.setPosition(0.0, 64.0, 0.0)
        player.lastTickPosX = player.posX
        player.lastTickPosY = player.posY
        player.lastTickPosZ = player.posZ
        val box = BulletHitboxHelper.fixedBoundingBox(player, null)
        assertEquals(player.entityBoundingBox.maxY + 0.0625, box.maxY, 1e-9)
    }

    @Test
    fun `player velocity comes from positions recorded every tick`() {
        val player = TestPlayer(TestWorld())
        player.setPosition(0.0, 64.0, 0.0)
        BulletHitboxHelper.onPlayerTick(player)
        player.setPosition(0.2, 64.0, 0.0)
        BulletHitboxHelper.onPlayerTick(player)
        // 服务端玩家的 motion 基本为 0，判断是否在移动要用位置差
        assertEquals(0.2, BulletHitboxHelper.currentVelocity(player).x, 1e-9)
        BulletHitboxHelper.onPlayerLoggedOut(player)
        assertEquals(0.0, BulletHitboxHelper.currentVelocity(player).length(), 0.0)
    }

    @Test
    fun `headshot is decided by height around the eyes only`() {
        val player = TestPlayer(TestWorld())
        player.setPosition(0.0, 64.0, 0.0)
        val eye = 64.0 + player.eyeHeight
        assertTrue(BulletHitRules.isHeadShot(player, Vec3d(0.3, eye + 0.2, -0.3)))
        assertTrue(BulletHitRules.isHeadShot(player, Vec3d(5.0, eye - 0.2, 5.0)))
        assertFalse(BulletHitRules.isHeadShot(player, Vec3d(0.0, eye - 0.3, 0.0)))
        assertFalse(BulletHitRules.isHeadShot(player, Vec3d(0.0, 65.0, 0.0)))
    }

    @Test
    fun `endermen and their subclasses get direct bullet damage without being listed`() {
        val world = TestWorld()
        val config = LegacyConfigManager.compat
        val previous = config.teleportDodgeEntityIds
        try {
            config.teleportDodgeEntityIds = emptyList()
            assertTrue(BulletHitRules.ignoresIndirectDamage(net.minecraft.entity.monster.EntityEnderman(world)))
            // 模组的末影人子类
            assertTrue(BulletHitRules.ignoresIndirectDamage(object : net.minecraft.entity.monster.EntityEnderman(world) {}))
            assertFalse(BulletHitRules.ignoresIndirectDamage(EntityPig(world)))
            // 不继承末影人的实体写在列表里
            config.teleportDodgeEntityIds = listOf("minecraft:pig")
            assertTrue(BulletHitRules.ignoresIndirectDamage(EntityPig(world)))
        } finally {
            config.teleportDodgeEntityIds = previous
        }
    }

    @Test
    fun `every hitbox of a dragon has its own head height`() {
        val dragon = net.minecraft.entity.boss.EntityDragon(TestWorld())
        for (part in dragon.parts!!) {
            part.setLocationAndAngles(10.0, 64.0, -5.0, 0.0f, 0.0f)
            val eye = 64.0 + part.height * 0.85
            assertTrue(BulletHitRules.isHeadShot(part, Vec3d(10.0, eye + 0.2, -5.0)))
            assertFalse(BulletHitRules.isHeadShot(part, Vec3d(10.0, eye - 0.3, -5.0)))
        }
    }

    @Test
    fun `void and melee damage only apply to listed entities`() {
        val pig = EntityPig(TestWorld())
        val config = LegacyConfigManager.compat
        try {
            assertFalse(BulletHitRules.takesVoidDamage(pig) || BulletHitRules.takesMeleeDamage(pig))
            config.voidDamageEntityIds = listOf("minecraft:pig")
            assertTrue(BulletHitRules.takesVoidDamage(pig))
            assertFalse(BulletHitRules.takesMeleeDamage(pig))
            config.pretendMeleeDamageEntityIds = listOf("Minecraft:Pig")
            assertTrue(BulletHitRules.takesMeleeDamage(pig))
        } finally {
            config.voidDamageEntityIds = emptyList()
            config.pretendMeleeDamageEntityIds = emptyList()
        }
    }

    @Test
    fun `damage ignore list protects listed entities only when enabled`() {
        val frame = EntityItemFrame(TestWorld())
        val config = LegacyConfigManager.common
        val previous = config.enableBulletDamageIgnoreList
        try {
            config.enableBulletDamageIgnoreList = false
            assertFalse(BulletHitRules.isDamageIgnored(frame))
            config.enableBulletDamageIgnoreList = true
            assertTrue(BulletHitRules.isDamageIgnored(frame))
            assertFalse(BulletHitRules.isDamageIgnored(EntityPig(TestWorld())))
        } finally {
            config.enableBulletDamageIgnoreList = previous
        }
    }

    @Test
    fun `bullets pass through team mates when friendly fire is off and the option is on`() {
        val world = TestWorld()
        val shooter = TestPlayer(world)
        val mate = TestPlayer(world)
        val scoreboard = world.scoreboard
        val team = scoreboard.createTeam("tacz_test_team")
        team.allowFriendlyFire = false
        scoreboard.addPlayerToTeam(shooter.name, team.name)
        val config = LegacyConfigManager.common
        val previous = config.ignoreTeamFriendlyFire
        try {
            config.ignoreTeamFriendlyFire = false
            assertFalse(BulletHitRules.isFriendlyFirePassThrough(shooter, mate))
            config.ignoreTeamFriendlyFire = true
            assertTrue("同名测试玩家在同一队伍", BulletHitRules.isFriendlyFirePassThrough(shooter, mate))
            team.allowFriendlyFire = true
            assertFalse(BulletHitRules.isFriendlyFirePassThrough(shooter, mate))
            assertFalse(BulletHitRules.isFriendlyFirePassThrough(shooter, EntityPig(world)))
        } finally {
            config.ignoreTeamFriendlyFire = previous
        }
    }
}
