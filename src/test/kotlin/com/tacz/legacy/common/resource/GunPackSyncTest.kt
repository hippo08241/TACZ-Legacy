package com.tacz.legacy.common.resource

import net.minecraft.util.ResourceLocation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

class GunPackSyncTest {
    private lateinit var gameDir: File

    @Before
    fun setUp() {
        gameDir = Files.createTempDirectory("tacz-pack-sync").toFile()
        TACZGunPackRuntimeRegistry.clearForTests()
        DefaultGunPackExporter.exportIfNeeded(gameDir)
    }

    @After
    fun tearDown() {
        TACZGunPackRuntimeRegistry.clearForTests()
        gameDir.deleteRecursively()
    }

    @Test
    fun `sync entries cover only logic data and survive an encode decode round trip`() {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val entries = snapshot.syncEntries
        assertTrue(entries.isNotEmpty())
        assertTrue(entries.all { it.type.synced })
        assertTrue(entries.none { it.type == TACZPackEntryType.GUN_DISPLAY || it.type == TACZPackEntryType.DATA_SCRIPT })

        val payload = TACZPackSyncCodec.encode(entries)
        // 默认枪包压缩后应远小于原文（约 30KB 量级），远低于数据包上限
        assertTrue("payload ${payload.size} bytes", payload.size < 512 * 1024)
        assertEquals(entries, TACZPackSyncCodec.decode(payload))
    }

    @Test
    fun `replaying synced entries reproduces the server logic data`() {
        val local = TACZGunPackRuntimeRegistry.getSnapshot()
        val remote = TACZGunPackRuntimeRegistry.buildRemoteData(TACZPackSyncCodec.decode(TACZPackSyncCodec.encode(local.syncEntries)))

        assertEquals(local.guns.keys.toList(), remote.guns.keys.toList())
        local.guns.forEach { (id, gun) ->
            assertEquals(id.toString(), gun.index, remote.guns.getValue(id).index)
            assertEquals(id.toString(), gun.data.raw, remote.guns.getValue(id).data.raw)
        }
        assertEquals(local.attachments.keys.toList(), remote.attachments.keys.toList())
        local.attachments.forEach { (id, attachment) ->
            assertEquals(id.toString(), attachment.data.raw, remote.attachments.getValue(id).data.raw)
        }
        assertEquals(local.ammos, remote.ammos)
        assertEquals(local.recipes, remote.recipes)
        assertEquals(local.recipeFilters, remote.recipeFilters)
        assertEquals(local.attachmentTags, remote.attachmentTags)
        assertEquals(local.allowAttachmentTags, remote.allowAttachmentTags)
        assertEquals(local.blocks.keys, remote.blocks.keys)
        assertTrue(remote.issues.isEmpty())
    }

    @Test
    fun `remote data replaces logic data but keeps local displays until cleared`() {
        val local = TACZGunPackRuntimeRegistry.getSnapshot()
        val ak47 = ResourceLocation("tacz", "ak47")
        val dataId = local.guns.getValue(ak47).index.data!!
        val modified = local.syncEntries.map { entry ->
            if (entry.type == TACZPackEntryType.GUN_DATA && entry.id == dataId) {
                val json = TACZJson.parseObject(entry.text)
                json.addProperty("rpm", 123)
                entry.copy(text = json.toString())
            } else {
                entry
            }
        }

        val applied = TACZGunPackRuntimeRegistry.applyRemoteData(TACZGunPackRuntimeRegistry.buildRemoteData(modified))
        assertTrue(TACZGunPackRuntimeRegistry.hasRemoteData())
        assertSame(applied, TACZGunPackRuntimeRegistry.getSnapshot())
        assertEquals(123, applied.guns.getValue(ak47).data.roundsPerMinute)
        assertEquals(123, GunDataAccessor.getGunData(ak47)!!.roundsPerMinute)
        assertSame(local.gunDisplays, applied.gunDisplays)
        assertSame(local.translations, applied.translations)
        assertSame(local.dataScripts, applied.dataScripts)
        assertSame(local, TACZGunPackRuntimeRegistry.getLocalSnapshot())

        assertTrue(TACZGunPackRuntimeRegistry.clearRemoteData())
        assertFalse(TACZGunPackRuntimeRegistry.clearRemoteData())
        assertSame(local, TACZGunPackRuntimeRegistry.getSnapshot())
        assertEquals(600, GunDataAccessor.getGunData(ak47)!!.roundsPerMinute)
    }

    @Test
    fun `local reload while connected keeps the remote logic data on top`() {
        val ak47 = ResourceLocation("tacz", "ak47")
        val remote = TACZGunPackRuntimeRegistry.buildRemoteData(
            TACZGunPackRuntimeRegistry.getSnapshot().syncEntries.filterNot { it.type == TACZPackEntryType.GUN_INDEX && it.id == ak47 },
        )
        TACZGunPackRuntimeRegistry.applyRemoteData(remote)
        assertFalse(TACZGunPackRuntimeRegistry.getSnapshot().guns.containsKey(ak47))

        TACZGunPackRuntimeRegistry.reload(gameDir)
        assertFalse(TACZGunPackRuntimeRegistry.getSnapshot().guns.containsKey(ak47))
        assertTrue(TACZGunPackRuntimeRegistry.getLocalSnapshot().guns.containsKey(ak47))
    }

    @Test
    fun `decoder rejects wrong versions and skips unknown entry types`() {
        val wrongVersion = gzip { out -> out.writeInt(99); out.writeInt(0) }
        try {
            TACZPackSyncCodec.decode(wrongVersion)
            fail("expected IOException")
        } catch (expected: IOException) {
        }

        val unknownType = gzip { out ->
            out.writeInt(1)
            out.writeInt(2)
            out.writeUTF("SOMETHING_NEW")
            out.writeUTF("tacz:foo")
            out.writeInt(2)
            out.write("{}".toByteArray())
            out.writeUTF("AMMO_INDEX")
            out.writeUTF("tacz:bar")
            out.writeInt(2)
            out.write("{}".toByteArray())
        }
        val decoded = TACZPackSyncCodec.decode(unknownType)
        assertEquals(listOf(TACZPackSyncEntry(TACZPackEntryType.AMMO_INDEX, ResourceLocation("tacz", "bar"), "{}")), decoded)

        try {
            TACZPackSyncCodec.decode(byteArrayOf(1, 2, 3))
            fail("expected IOException")
        } catch (expected: IOException) {
        }
    }

    private fun gzip(writer: (DataOutputStream) -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(GZIPOutputStream(bytes)).use(writer)
        return bytes.toByteArray()
    }
}
