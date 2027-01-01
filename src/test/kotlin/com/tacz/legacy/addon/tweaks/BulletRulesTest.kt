package com.tacz.legacy.addon.tweaks

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.tacz.legacy.addon.tweaks.bullet.BlockInteraction
import com.tacz.legacy.addon.tweaks.bullet.BlockNames
import com.tacz.legacy.addon.tweaks.bullet.BlockTest
import com.tacz.legacy.addon.tweaks.bullet.BulletInteractions
import com.tacz.legacy.addon.tweaks.bullet.BulletRule
import com.tacz.legacy.addon.tweaks.bullet.BulletRules
import com.tacz.legacy.addon.tweaks.bullet.BulletTarget
import com.tacz.legacy.addon.tweaks.bullet.Coordinates
import com.tacz.legacy.addon.tweaks.bullet.HitOutcome
import com.tacz.legacy.addon.tweaks.bullet.ParticleEffect
import com.tacz.legacy.addon.tweaks.bullet.Pierce
import com.tacz.legacy.addon.tweaks.bullet.ShieldInteraction
import com.tacz.legacy.addon.tweaks.bullet.Shot
import com.tacz.legacy.addon.tweaks.bullet.WhizzSounds
import com.tacz.legacy.addon.tweaks.bullet.convertOldInteraction
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZPackAccumulator
import com.tacz.legacy.common.resource.TACZPackEntryType
import net.minecraft.block.Block
import net.minecraft.block.BlockStoneBrick
import net.minecraft.init.Blocks
import net.minecraft.init.Bootstrap
import net.minecraft.util.EnumParticleTypes
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Vec3d
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BulletRulesTest {
    @Before
    fun setUp(): Unit = Bootstrap.register()

    @After
    fun tearDown(): Unit = TACZGunPackRuntimeRegistry.clearForTests()

    private fun json(text: String): JsonObject = JsonParser().parse(text).asJsonObject

    private fun matches(name: String, block: Block, meta: Int = 0): Boolean = BlockNames.matcher(name)(block.getStateFromMeta(meta))

    @Test
    fun `block names of newer versions find the old blocks`() {
        assertTrue(matches("minecraft:stone_bricks", Blocks.STONEBRICK, 0))
        assertFalse(matches("minecraft:stone_bricks", Blocks.STONEBRICK, 2))
        assertTrue(matches("minecraft:cracked_stone_bricks", Blocks.STONEBRICK, 2))
        assertTrue(matches("minecraft:granite", Blocks.STONE, 1))
        assertFalse(matches("minecraft:stone", Blocks.STONE, 1))
        // 눕힌 통나무와 이중 반블록도 같은 블록이다
        assertTrue(matches("minecraft:birch_log", Blocks.LOG, 2 or 4))
        assertTrue(matches("minecraft:cobblestone_slab", Blocks.DOUBLE_STONE_SLAB, 3))
        // 모루는 방향이 아니라 손상 단계로 구분한다
        assertTrue(matches("minecraft:chipped_anvil", Blocks.ANVIL, 1 or 4))
        assertFalse(matches("minecraft:anvil", Blocks.ANVIL, 1 or 4))
        assertTrue(matches("minecraft:iron_door", Blocks.IRON_DOOR))
        assertTrue(matches("minecraft:redstone_lamp", Blocks.LIT_REDSTONE_LAMP))
        // 1.12에 없는 블록은 어떤 블록과도 맞지 않는다
        assertFalse(matches("minecraft:pointed_dripstone", Blocks.STONE))
    }

    @Test
    fun `block tags come from the pack, the tools and the ore dictionary`() {
        fun tag(name: String, block: Block, meta: Int = 0) =
            BlockNames.tagMatcher(ResourceLocation(name), { if (it.toString() == "test:metal") listOf("minecraft:iron_block", "#test:more") else if (it.toString() == "test:more") listOf("minecraft:anvil", "#test:metal") else emptyList() })(
                block.getStateFromMeta(meta),
            )
        assertTrue(tag("test:metal", Blocks.IRON_BLOCK))
        assertTrue("중첩된 태그와 서로 부르는 태그", tag("test:metal", Blocks.ANVIL))
        assertFalse(tag("test:metal", Blocks.STONE))
        assertTrue(tag("minecraft:stone_bricks", Blocks.STONEBRICK, 3))
        assertFalse(tag("unknown:tag", Blocks.STONE))
    }

    @Test
    fun `block states are read with their properties`() {
        assertEquals(BlockStoneBrick.EnumType.CRACKED, BlockNames.state("minecraft:cracked_stone_bricks").getValue(BlockStoneBrick.VARIANT))
        assertEquals("east", BlockNames.state("minecraft:furnace[facing=east,lit=false]").getValue(net.minecraft.block.BlockFurnace.FACING).getName())
        assertSame(Blocks.ANVIL, BlockNames.state("minecraft:damaged_anvil").block)
        assertEquals(2, BlockNames.state("minecraft:damaged_anvil").getValue(net.minecraft.block.BlockAnvil.DAMAGE))
        assertThrows(RuntimeException::class.java) { BlockNames.state("minecraft:deepslate") }
    }

    @Test
    fun `conditions on blocks can be combined`() {
        val test = BlockTest.parse(
            json(
                """{"type":"all_of","terms":[{"type":"regex","regex":".*stone.*"},{"type":"inverted","term":{"type":"block","values":["minecraft:stone"]}},
                    {"type":"any_of","terms":[{"type":"block","values":["minecraft:stone_bricks","minecraft:sandstone"]},{"type":"block_tag","values":["#x:y"]}]}]}""",
            ),
        )
        fun accepts(block: Block) = test.test(NoWorld, BlockPos.ORIGIN, block.defaultState)
        assertTrue(accepts(Blocks.STONEBRICK))
        assertTrue(accepts(Blocks.SANDSTONE))
        assertFalse(accepts(Blocks.STONE))
        assertFalse(accepts(Blocks.DIRT))
        assertTrue(BlockTest.parse(json("""{"type":"predicate","predicate":{"blocks":["minecraft:furnace"],"state":{"facing":"west"}}}""")).test(NoWorld, BlockPos.ORIGIN, BlockNames.state("minecraft:furnace[facing=west]")))
        assertThrows(RuntimeException::class.java) { BlockTest.parse(json("""{"type":"nonsense"}""")) }
    }

    @Test
    fun `targets look at the weapon`() {
        val rifle = Shot(null, ResourceLocation("tacz", "ak47"), 8f)
        fun test(text: String) = BulletTarget.parse(json(text)).test(rifle)
        assertTrue(test("""{"type":"gun","values":["tacz:ak47"]}"""))
        assertTrue(test("""{"type":"regex","match":"gun","regex":"tacz:ak.*"}"""))
        assertTrue(test("""{"type":"inverted","term":{"type":"gun","values":["tacz:m4a1"]}}"""))
        // 총알이 없으면(근접) 총알에 대한 조건은 맞지 않는다
        assertFalse(test("""{"type":"damage","values":[{"min":1}]}"""))
        assertFalse(test("""{"type":"random_chance","chance":1}"""))
        assertThrows(RuntimeException::class.java) { test("""{"type":"random_chance"}""") }
    }

    @Test
    fun `a rule with a low priority number, then a specific rule goes first`() {
        fun rule(text: String): BulletRule = BlockInteraction(json(text))
        val general = rule("{}")
        val forGuns = rule("""{"target":{"type":"gun","values":["a:b"]}}""")
        val forBlocks = rule("""{"blocks":["minecraft:glass"]}""")
        val late = rule("""{"priority":1,"blocks":["minecraft:glass"],"target":{"type":"gun","values":["a:b"]}}""")
        assertEquals(listOf(forGuns, forBlocks, general, late), listOf(late, general, forBlocks, forGuns).sortedWith(BulletRule.ORDER))
    }

    @Test
    fun `defaults of a rule`() {
        val rule = BlockInteraction(json("""{"block_break":{"type":"dynamic_damage","modifier":2,"multiplier":3}}"""))
        assertEquals(Pierce.Type.NEVER, rule.pierce.type)
        assertEquals(21f, rule.blockBreak.damageOf(5f), 0f)
        assertTrue(rule.blockBreak.accumulate)
        assertFalse(rule.blockBreak.drop)
        assertTrue(rule.blockBreak.accepts(Blocks.STONE.defaultState, 1.5f))
        // 경도가 0인 블록은 부술 수 있고, 부술 수 없는 블록은 경도를 직접 적어야 한다
        assertTrue(rule.blockBreak.accepts(Blocks.TNT.defaultState, 0f))
        assertFalse(rule.blockBreak.accepts(Blocks.BEDROCK.defaultState, -1f))
        val withTier = BlockInteraction(json("""{"block_break":{"type":"instant","tier":"minecraft:iron","hardness":{"max":10}}}""")).blockBreak
        assertTrue(withTier.accepts(Blocks.STONE.defaultState, 1.5f))
        // 채굴 단계는 게임이 시작될 때 Forge가 정한다
        Blocks.OBSIDIAN.setHarvestLevel("pickaxe", 3)
        assertFalse(withTier.accepts(Blocks.OBSIDIAN.defaultState, 5f))
        assertFalse(withTier.accepts(Blocks.STONE.defaultState, 11f))
        assertThrows(RuntimeException::class.java) { BlockInteraction(json("""{"block_break":{"type":"count"}}""")) }
        assertThrows(RuntimeException::class.java) { BlockInteraction(json("""{"pierce":{"type":"damage","damage_falloff":"two"}}""")) }
    }

    /** 1.20.1에서 맨손 플레이어(공중이라 속도 0.2)에 피해를 더한 것과 같은 계산 */
    @Test
    fun `damage becomes progress of breaking the block`() {
        assertEquals((0.2f + 8f) / 0.3f / 30f, BulletInteractions.breakProgress(8f, 0f, 0.3f), 1.0e-5f)
        assertTrue("방어 관통이 높으면 더 빨리", BulletInteractions.breakProgress(8f, 0.5f, 2f) > BulletInteractions.breakProgress(8f, 0f, 2f))
        assertEquals(1f, BulletInteractions.breakProgress(0f, 0f, 0f), 0f)
        assertEquals(0f, BulletInteractions.breakProgress(100f, 1f, -1f), 0f)
    }

    @Test
    fun `a shield lets a part of the damage through`() {
        val shield = ShieldInteraction(
            json("""{"damage":{"falloff":2,"multiplier":0.5},"disable":{"duration":10,"chance":0.2},"durability":{"type":"dynamic_damage","modifier":1,"multiplier":0.5}}"""),
        )
        assertEquals(4f, shield.passing(10f), 0f)
        assertEquals(0f, shield.passing(1f), 0f)
        assertEquals(6, shield.durabilityDamage(11))
        assertEquals(10, shield.disableTicks)
        assertTrue(shield.disableConditional)
        // 아무것도 적지 않으면 내구도와 재사용 대기시간은 그대로다
        assertEquals(0, ShieldInteraction(json("{}")).durabilityDamage(11))
        assertEquals(0, ShieldInteraction(json("{}")).disableTicks)
    }

    @Test
    fun `the format of older versions is converted`() {
        val rule = BlockInteraction(
            convertOldInteraction(
                json(
                    """{"blocks":["minecraft:glass"],"guns":["tacz:ak47"],"drop":true,"block_break":{"type":"count","count":3},
                        "pierce":{"type":"count","condition":"on_break","count":2,"damage_falloff":1.5,"require_gun_pierce":true}}""",
                ),
            ),
        )
        assertTrue(rule.targets.single().test(Shot(null, ResourceLocation("tacz:ak47"), 1f)))
        assertFalse(rule.targets.single().test(Shot(null, ResourceLocation("tacz:m4a1"), 1f)))
        assertEquals(3, rule.blockBreak.count)
        assertTrue(rule.blockBreak.drop)
        assertTrue(rule.pierce.conditional)
        assertEquals(1.5f, rule.pierce.damageFalloff, 0f)
        assertTrue(rule.gunPierce.required)
        assertFalse(rule.gunPierce.consume)
    }

    @Test
    fun `particles of newer versions are read`() {
        fun particle(text: String) = ParticleEffect(json("""{"particle":"$text"}"""))
        val block = particle("minecraft:block minecraft:cracked_stone_bricks").resolve(null)
        assertEquals(EnumParticleTypes.BLOCK_CRACK, block.type)
        assertEquals(Block.getStateId(BlockNames.state("minecraft:cracked_stone_bricks")), block.args.single())
        assertEquals(Block.getStateId(Blocks.DIRT.defaultState), particle("minecraft:block %s").resolve(Blocks.DIRT.defaultState).args.single())
        assertEquals(Vec3d(1.0, 0.5, 0.0), particle("minecraft:dust 1 0.5 0 1").resolve(null).color)
        assertEquals(EnumParticleTypes.ITEM_CRACK, particle("minecraft:item minecraft:charcoal").resolve(null).type)
        assertThrows(RuntimeException::class.java) { particle("minecraft:sculk_soul") }
    }

    @Test
    fun `local coordinates follow the bullet`() {
        val local = Coordinates.parse(json("""{"type":"local","x":1,"y":2,"z":3}"""))
        val east = local.position(Vec3d(10.0, 0.0, 0.0), Vec3d(5.0, 0.0, 0.0))
        assertEquals(13.0, east.x, 1.0e-9)
        assertEquals(2.0, east.y, 1.0e-9)
        assertEquals("왼쪽이 x", -1.0, east.z, 1.0e-9)
        assertEquals(Vec3d(1.0, 2.0, 3.0), Coordinates.parse(json("""{"type":"absolute","x":1,"y":2,"z":3}""")).position(Vec3d.ZERO, Vec3d.ZERO))
        assertEquals(Vec3d(5.0, 0.0, 0.0), Coordinates.parse(null).position(Vec3d(5.0, 0.0, 0.0), Vec3d.ZERO))
    }

    @Test
    fun `the nearest sound is used when a bullet passes`() {
        val whizz = WhizzSounds(json("""{"sounds":[{"threshold":5,"sound":{"sound":"pack:mid"}},{"threshold":2,"sound":[{"sound":"pack:near"},{"sound":"pack:more"}]}]}"""))
        assertEquals(listOf("pack:near", "pack:more"), whizz.at(1.0).map { it.sound.toString() })
        assertEquals(listOf("pack:mid"), whizz.at(3.0).map { it.sound.toString() })
        assertEquals(emptyList<Any>(), whizz.at(6.0))
    }

    /** TaCZ Tweaks의 예제 팩과 같은 구조 */
    @Test
    fun `rules are read from gun packs`() {
        val files = TACZPackAccumulator()
        fun file(type: TACZPackEntryType, name: String, text: String) = files.accept(type, ResourceLocation("pack", name), text)
        file(TACZPackEntryType.ADDON_BULLET_INTERACTION, "glass", """{"type":"block","blocks":["#pack:clear"],"pierce":{"type":"damage","damage_falloff":2}}""")
        file(TACZPackEntryType.ADDON_BULLET_INTERACTION, "broken", """{"type":"block","pierce":{"type":"nonsense"}}""")
        file(TACZPackEntryType.ADDON_BULLET_INTERACTION, "dragon", """{"type":"entity","entities":["minecraft:ender_dragon"],"damage":{"modifier":-10},"pierce":{"type":"never"}}""")
        file(TACZPackEntryType.ADDON_BULLET_PARTICLE, "blood", """{"type":"entity","kill":{"particle":"minecraft:block minecraft:redstone_block","count":20}}""")
        file(TACZPackEntryType.ADDON_BULLET_SOUND, "constant", """{"type":"constant","interval":2,"sounds":[{"sound":"minecraft:item.firecharge.use"}]}""")
        file(TACZPackEntryType.ADDON_BULLET_SOUND, "airspace", """{"type":"airspace"}""")
        file(TACZPackEntryType.ADDON_BLOCK_TAG, "clear", """{"values":["minecraft:glass"]}""")
        file(TACZPackEntryType.ADDON_BLOCK_TAG, "clear", """{"values":[{"id":"minecraft:ice","required":false}]}""")
        val snapshot = files.build()
        assertEquals("소리 규칙만 클라이언트에 보낸다", setOf(TACZPackEntryType.ADDON_BULLET_SOUND), snapshot.syncEntries.map { it.type }.toSet())
        TACZGunPackRuntimeRegistry.applyRemoteData(snapshot)

        assertEquals("잘못된 파일만 빠진다", listOf("pack:glass"), BulletRules.blocks.map { it.first.toString() })
        val glass = BulletRules.blocks.single().second.blocks.single()
        assertTrue(glass.test(NoWorld, BlockPos.ORIGIN, Blocks.GLASS.defaultState))
        assertTrue("여러 팩의 같은 태그는 합친다", glass.test(NoWorld, BlockPos.ORIGIN, Blocks.ICE.defaultState))
        assertEquals(1, BulletRules.entities.size)
        assertEquals(20, BulletRules.entityParticles.single().second.of(HitOutcome.FINISH).single().count)
        assertEquals(emptyList<Any>(), BulletRules.entityParticles.single().second.of(HitOutcome.HIT))
        assertEquals(2, BulletRules.constantSounds.single().second.interval)
        assertNull(BulletRules.find(BulletRules.blocks, { Shot(null, ResourceLocation("tacz:ak47"), 1f) }, { bulletInteractions }) { false })
    }
}
