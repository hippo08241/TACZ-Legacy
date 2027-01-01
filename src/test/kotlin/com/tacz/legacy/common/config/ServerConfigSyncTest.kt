package com.tacz.legacy.common.config

import io.netty.buffer.Unpooled
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.network.ByteBufUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerConfigSyncTest {
    @After
    fun tearDown() {
        LegacyConfigManager.clearRemoteServerConfig()
    }

    @Test
    fun `server config survives an encode and decode round trip`() {
        val local = LegacyConfigManager.server
        val saved = local.copy()
        try {
            local.enableTableFilter = false
            local.ammoBoxStackSize = 7
            local.damageBaseMultiplier = 1.5
            local.interactKeyWhitelistBlocks = listOf("minecraft:lever", "minecraft:stone_button")
            local.materialSubstitutes = listOf("minecraft:blue_ice=minecraft:ice, minecraft:packed_ice")
            local.headShotAabb = listOf("minecraft:zombie [0, 1, 2, 3, 4, 5]")
            val decoded = LegacyConfigManager.decodeServerConfig(LegacyConfigManager.encodeServerConfig()).server
            assertEquals(local, decoded)
        } finally {
            restore(local, saved)
        }
    }

    @Test
    fun `unknown keys from a newer server are skipped`() {
        val out = Unpooled.buffer()
        ByteBufUtils.writeVarInt(out, 2, 5)
        // 이 버전이 모르는 항목
        ByteBufUtils.writeUTF8String(out, "SomeFutureOption")
        ByteBufUtils.writeVarInt(out, 3, 5)
        out.writeBytes(byteArrayOf(1, 2, 3))
        // 아는 항목
        ByteBufUtils.writeUTF8String(out, "AmmoBoxStackSize")
        ByteBufUtils.writeVarInt(out, 4, 5)
        out.writeInt(9)
        val bytes = ByteArray(out.readableBytes()).also { out.readBytes(it) }
        assertEquals(9, LegacyConfigManager.decodeServerConfig(bytes).server.ammoBoxStackSize)
    }

    @Test
    fun `remote values replace local ones until disconnect`() {
        val local = LegacyConfigManager.server
        val remote = ServerConfigValues(enableCrawl = false, interactKeyWhitelistBlocks = listOf("minecraft:stone"))
        LegacyConfigManager.applyRemoteServerConfig(remote)
        assertSame(remote, LegacyConfigManager.server)
        assertTrue(InteractKeyConfigRead.canInteractBlock(ResourceLocation("minecraft", "stone")))
        LegacyConfigManager.clearRemoteServerConfig()
        assertSame(local, LegacyConfigManager.server)
        assertFalse(InteractKeyConfigRead.canInteractBlock(ResourceLocation("minecraft", "stone")))
    }

    private fun restore(target: ServerConfigValues, saved: ServerConfigValues) {
        ConfigDefinitions.SERVER.forEach { option ->
            @Suppress("UNCHECKED_CAST")
            (option.property as kotlin.reflect.KMutableProperty1<ServerConfigValues, Any?>).set(target, option.property.get(saved))
        }
    }
}
