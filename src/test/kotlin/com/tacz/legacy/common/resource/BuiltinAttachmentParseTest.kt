package com.tacz.legacy.common.resource

import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** builtin_attachments 的三种写法（上游 BuiltInAttachmentSerializer）。 */
class BuiltinAttachmentParseTest {
    private fun parseGun(json: String): TACZPackAccumulator {
        val accumulator = TACZPackAccumulator()
        accumulator.accept(TACZPackEntryType.GUN_DATA, ResourceLocation("test", "gun"), json)
        return accumulator
    }

    private fun builtin(json: String): Map<String, TACZBuiltinAttachmentDefinition> =
        parseGun(json).gunData.getValue(ResourceLocation("test", "gun")).builtinAttachments

    @Test
    fun `string form is a display only builtin attachment`() {
        val scope = builtin("""{"builtin_attachments": {"scope": "tacz:scope_aug_default"}}""").getValue("scope")
        assertEquals(ResourceLocation("tacz", "scope_aug_default"), scope.displayAttachment)
        assertEquals(listOf(ResourceLocation("tacz", "scope_aug_default")), scope.attachments)
        assertNull(scope.defaultAttachment)
        assertEquals(false, scope.showIcon)
    }

    @Test
    fun `object form lists optional oem attachments and the default one`() {
        val stock = builtin(
            """{"builtin_attachments": {"stock": {"attachments": ["tacz:oem_stock_light", "tacz:oem_stock_heavy"], "default_attached": "tacz:oem_stock_tactical"}}}""",
        ).getValue("stock")
        assertEquals(ResourceLocation("tacz", "oem_stock_tactical"), stock.defaultAttachment)
        assertTrue(ResourceLocation("tacz", "oem_stock_tactical") in stock.attachments)
        assertEquals(3, stock.attachments.size)
        assertNull(stock.displayAttachment)
        assertEquals(true, stock.showIcon)
    }

    @Test
    fun `array form and display attachment are read, broken slots are skipped`() {
        val accumulator = parseGun(
            """{"builtin_attachments": {"grip": ["tacz:a", "tacz:b"], "scope": {"display_attachment": "tacz:c", "show_icon": false}, "stock": 5}}""",
        )
        val parsed = accumulator.gunData.getValue(ResourceLocation("test", "gun")).builtinAttachments
        assertEquals(listOf(ResourceLocation("tacz", "a"), ResourceLocation("tacz", "b")), parsed.getValue("grip").attachments)
        assertEquals(ResourceLocation("tacz", "c"), parsed.getValue("scope").displayAttachment)
        assertEquals(false, parsed.getValue("scope").showIcon)
        assertTrue("stock" !in parsed)
        assertEquals(1, accumulator.issues.size)
    }
}
