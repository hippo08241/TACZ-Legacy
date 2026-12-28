package com.tacz.legacy.common.config

import net.minecraft.block.Block
import net.minecraft.init.Blocks
import net.minecraft.init.Bootstrap
import net.minecraft.util.ResourceLocation
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class InteractKeyConfigReadTest {
    @After
    fun restoreDefaults() {
        reload()
    }

    @Test
    fun `default blocks match the upstream tag`() {
        reload()
        val allowed = listOf<Block>(
            Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.ENDER_CHEST, Blocks.CRAFTING_TABLE, Blocks.FURNACE, Blocks.LIT_FURNACE,
            Blocks.LEVER, Blocks.WOODEN_BUTTON, Blocks.STONE_BUTTON, Blocks.OAK_DOOR, Blocks.TRAPDOOR, Blocks.OAK_FENCE_GATE,
            Blocks.BED, Blocks.ANVIL, Blocks.WHITE_SHULKER_BOX, Blocks.STANDING_SIGN,
        )
        allowed.forEach { assertTrue("${it.registryName}", InteractKeyConfigRead.canInteractBlock(it)) }
        // 철문·철 다락문은 손으로 열리지 않으므로 원작 태그에도 없음
        listOf<Block>(Blocks.STONE, Blocks.IRON_DOOR, Blocks.IRON_TRAPDOOR, Blocks.OAK_FENCE)
            .forEach { assertFalse("${it.registryName}", InteractKeyConfigRead.canInteractBlock(it)) }
    }

    @Test
    fun `default entities match the upstream tag`() {
        reload()
        assertTrue(InteractKeyConfigRead.canInteractEntity(ResourceLocation("minecraft", "villager")))
        assertTrue(InteractKeyConfigRead.canInteractEntity(ResourceLocation("minecraft", "boat")))
        assertFalse(InteractKeyConfigRead.canInteractEntity(ResourceLocation("minecraft", "zombie")))
    }

    @Test
    fun `config whitelist adds and blacklist overrides the defaults`() {
        reload(
            blockWhitelist = listOf("minecraft:stone"),
            blockBlacklist = listOf("minecraft:chest", "minecraft:wooden_door"),
            entityBlacklist = listOf("minecraft:villager"),
        )
        assertTrue(InteractKeyConfigRead.canInteractBlock(Blocks.STONE))
        assertFalse(InteractKeyConfigRead.canInteractBlock(Blocks.CHEST))
        assertFalse(InteractKeyConfigRead.canInteractBlock(Blocks.OAK_DOOR))
        assertTrue(InteractKeyConfigRead.canInteractBlock(Blocks.TRAPPED_CHEST))
        assertFalse(InteractKeyConfigRead.canInteractEntity(ResourceLocation("minecraft", "villager")))
    }

    private fun reload(
        blockWhitelist: List<String> = emptyList(),
        blockBlacklist: List<String> = emptyList(),
        entityBlacklist: List<String> = emptyList(),
    ) = InteractKeyConfigRead.reload(blockWhitelist, emptyList(), blockBlacklist, entityBlacklist)

    companion object {
        @JvmStatic
        @BeforeClass
        fun bootstrap() {
            Bootstrap.register()
        }
    }
}
