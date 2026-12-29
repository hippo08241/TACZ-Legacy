package com.tacz.legacy.common.item

import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.AfterClass
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 默认枪包的转接器，加上一个带外观变体的小枪包 */
class SlotAdaptersTest {
    companion object {
        private lateinit var gameDir: File

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gameDir = Files.createTempDirectory("tacz-adapters").toFile()
            TACZGunPackRuntimeRegistry.clearForTests()
            DefaultGunPackExporter.exportIfNeeded(gameDir)
            val pack = File(gameDir, "tacz/skins")
            fun write(path: String, text: String) = File(pack, path).apply { parentFile.mkdirs() }.writeText(text)
            write("gunpack.meta.json", """{"namespace":"skins"}""")
            write("data/skins/data/attachment_variants/empty.json", "{}")
            fun variant(name: String, extra: String) = write(
                "data/skins/index/attachment_variants/$name.json",
                """{"name":"$name","display":"skins:$name","data":"skins:empty",$extra}""",
            )
            variant("late", """"targets":["tacz:sight_uh1"],"sort":5""")
            variant("early", """"target_tags":["tacz:scope_sight"],"sort":1""")
            write("data/skins/index/attachment_variants/broken.json", """{"name":"x","display":"skins:x","data":"skins:missing","targets":["tacz:sight_uh1"]}""")
            write("assets/skins/display/attachment_variants/early.json", """{"zoom":[3.0]}""")
            TACZGunPackRuntimeRegistry.reload(gameDir)
        }

        @JvmStatic
        @AfterClass
        fun tearDown() {
            TACZGunPackRuntimeRegistry.clearForTests()
            gameDir.deleteRecursively()
        }

        private fun id(path: String) = ResourceLocation("tacz", path)
        private fun skin(path: String) = ResourceLocation("skins", path)
        private val gunItem get() = LegacyItems.MODERN_KINETIC_GUN
        private fun gun(path: String) = ItemStack(gunItem).also { gunItem.setGunId(it, id(path)) }
        private fun attachment(path: String) = ItemStack(LegacyItems.ATTACHMENT).also { LegacyItems.ATTACHMENT.setAttachmentId(it, id(path)) }
    }

    @Test
    fun `available adapters follow the tag order of the gun`() {
        assertEquals(
            listOf("riser_pistol_low", "riser_pistol_mid", "riser_pistol_high", "riser_rail_mid", "riser_rail_high", "riser_rail_unity"),
            SlotAdapters.available(gun("m4a1"), AttachmentType.SCOPE).keys.map { it.path },
        )
        assertTrue(SlotAdapters.available(gun("m4a1"), AttachmentType.MUZZLE).isEmpty())
        assertTrue(SlotAdapters.available(gun("rpg7"), AttachmentType.SCOPE).isEmpty())
    }

    @Test
    fun `selected adapter decides which attachments fit`() {
        val gun = gun("deagle")
        assertFalse(gunItem.allowAttachment(gun, attachment("sight_rmr_dot")))

        assertTrue(SlotAdapters.select(gun, gunItem, AttachmentType.SCOPE, id("riser_pistol_high")))
        assertTrue(gunItem.allowAttachment(gun, attachment("sight_rmr_dot")))
        assertFalse(gunItem.allowAttachment(gun, attachment("sight_uh1")))
        assertNotNull(LegacyGunRefitRuntime.swapAttachment(gun, attachment("sight_rmr_dot"), AttachmentType.SCOPE))
        assertEquals(id("riser_pistol_high"), SlotAdapters.effective(gun, AttachmentType.SCOPE, id("sight_rmr_dot")))

        // 已装的配件在枪上或别的转接器上装不下时，必须先拆下
        val adapters = SlotAdapters.available(gun, AttachmentType.SCOPE)
        assertFalse(SlotAdapters.canSelect(gun, null, id("sight_rmr_dot")))
        assertTrue(SlotAdapters.canSelect(gun, adapters[id("riser_pistol_low")], id("sight_rmr_dot")))
        assertFalse(SlotAdapters.canSelect(gun, adapters[id("riser_pistol_low")], id("sight_uh1")))
        assertTrue(SlotAdapters.canSelect(gun, null, id("sight_uh1")))
        assertTrue(SlotAdapters.select(gun, gunItem, AttachmentType.SCOPE, null))
        assertNull(SlotAdapters.get(gun, AttachmentType.SCOPE))
    }

    @Test
    fun `unsupported or unknown adapters are rejected and ignored`() {
        val gun = gun("rpg7")
        assertFalse(SlotAdapters.select(gun, gunItem, AttachmentType.SCOPE, id("riser_pistol_high")))
        // 换枪包后 NBT 里可能留有不再支持的转接器：按没有转接器处理
        SlotAdapters.set(gun, AttachmentType.SCOPE, id("riser_pistol_high"))
        assertNull(SlotAdapters.selected(gun, AttachmentType.SCOPE))
        assertNull(SlotAdapters.effective(gun, AttachmentType.SCOPE, id("sight_rmr_dot")))
        assertFalse(SlotAdapters.select(gun("m4a1"), gunItem, AttachmentType.SCOPE, id("missing")))
    }

    @Test
    fun `attachment variants apply by id and tag and change the zoom`() {
        assertEquals(listOf(skin("early"), skin("late")), AttachmentVariants.available(id("sight_uh1")).map { it.first })
        val sight = attachment("sight_uh1")
        assertTrue(AttachmentVariants.select(sight, skin("early")))
        assertEquals(skin("early"), AttachmentVariants.selected(sight))

        // display 没有 zoom（或没有 display）的变体沿用原配件的倍率
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        assertArrayEquals(floatArrayOf(3.0f), TACZGunPackPresentation.resolveVariantZoomLevels(snapshot, skin("early")), 1e-6f)
        assertNull(TACZGunPackPresentation.resolveVariantZoomLevels(snapshot, skin("late")))

        assertFalse(AttachmentVariants.select(attachment("muzzle_silencer_ursus"), skin("early")))
        assertFalse(AttachmentVariants.select(sight, skin("broken")))
        assertTrue(AttachmentVariants.select(sight, null))
        assertNull(AttachmentVariants.get(sight))
    }
}
