package com.tacz.legacy.integration.jei

import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.integration.jei.JeiQueryData.Ammo
import com.tacz.legacy.integration.jei.JeiQueryData.AmmoQuery
import com.tacz.legacy.integration.jei.JeiQueryData.Attachment
import com.tacz.legacy.integration.jei.JeiQueryData.AttachmentQuery
import com.tacz.legacy.integration.jei.JeiQueryData.Gun
import com.tacz.legacy.integration.jei.JeiQueryData.GunAmmoQuery
import com.tacz.legacy.integration.jei.JeiQueryData.QueryPage
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JeiQueryDataTest {
    private fun id(path: String) = ResourceLocation("test", path)

    private fun gun(path: String, type: String = "rifle", sort: Int = 0, ammo: String? = "a") = Gun(id(path), type, sort, ammo?.let(::id))

    private fun scope(path: String, sort: Int = 0) = Attachment(id(path), AttachmentType.SCOPE, sort)

    private fun create(
        guns: List<Gun>,
        attachments: List<Attachment> = emptyList(),
        ammos: List<Ammo> = emptyList(),
        compatible: (Gun, Attachment) -> Boolean = { _, _ -> true },
        allowsType: (Gun, AttachmentType) -> Boolean = { _, _ -> true },
    ) = JeiQueryData.create(guns, attachments, ammos, compatible, allowsType)

    @Test
    fun `attachment pages are split by gun type in creative tab order`() {
        val data = create(listOf(gun("mg", "mg"), gun("r2", sort = 2), gun("r1", sort = 1), gun("p", "pistol")), listOf(scope("s")))

        assertEquals(
            listOf(listOf(id("p")), listOf(id("r1"), id("r2")), listOf(id("mg"))),
            data.attachmentQueries.map(AttachmentQuery::guns),
        )
    }

    @Test
    fun `guns beyond the page share the last slot`() {
        val query = create((0 until 63).map { gun("g%02d".format(it)) }, listOf(scope("s"))).attachmentQueries.single()

        assertEquals(60, query.guns.size)
        assertEquals(listOf(id("g60"), id("g61"), id("g62")), query.extraGuns)
    }

    @Test
    fun `gun pages need the slot while attachment pages only need compatibility`() {
        val data = create(listOf(gun("g")), listOf(scope("s")), allowsType = { _, _ -> false })

        assertEquals(1, data.attachmentQueries.size)
        assertTrue(data.gunAttachmentQueries.isEmpty())
    }

    @Test
    fun `guns of unknown type still list their attachments`() {
        val data = create(listOf(gun("g", type = "launcher")), listOf(scope("s")))

        assertTrue(data.attachmentQueries.isEmpty())
        assertEquals(listOf(id("s")), data.gunAttachmentQueries.single().attachments)
    }

    @Test
    fun `gun attachments are paged and sorted`() {
        val pages = create(listOf(gun("g")), (0 until 55).map { scope("s$it", sort = 100 - it) }).gunAttachmentQueries

        assertEquals(listOf(QueryPage(55, 1, 2), QueryPage(55, 2, 2)), pages.map { it.page })
        assertEquals(id("s54"), pages[0].attachments.first())
        assertEquals(listOf(id("s0")), pages[1].attachments)
    }

    @Test
    fun `ammo pages use the same pairs in both directions`() {
        val data = create(
            listOf(gun("g1", ammo = "a"), gun("g2", ammo = "b"), gun("g3", ammo = "a"), gun("g4", ammo = null)),
            ammos = listOf(Ammo(id("a"), 2), Ammo(id("b"), 1), Ammo(id("unused"), 0)),
        )

        assertEquals(listOf("g1" to "a", "g2" to "b", "g3" to "a").map { GunAmmoQuery(id(it.first), id(it.second)) }, data.gunAmmoQueries)
        assertEquals(
            listOf(AmmoQuery(id("b"), listOf(id("g2")), QueryPage(1, 1, 1)), AmmoQuery(id("a"), listOf(id("g1"), id("g3")), QueryPage(2, 1, 1))),
            data.ammoQueries,
        )
    }
}
