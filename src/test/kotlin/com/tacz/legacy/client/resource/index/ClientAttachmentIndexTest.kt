package com.tacz.legacy.client.resource.index

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class ClientAttachmentIndexTest {
    @Test
    fun `sights without views_fov use their fov`() {
        assertArrayEquals(floatArrayOf(35f), ClientAttachmentIndex.normalizeViewsFov(null, 35f), 0f)
        assertArrayEquals(floatArrayOf(35f), ClientAttachmentIndex.normalizeViewsFov(floatArrayOf(), 35f), 0f)
        assertArrayEquals(floatArrayOf(40f, 35f), ClientAttachmentIndex.normalizeViewsFov(floatArrayOf(40f, -1f), 35f), 0f)
    }
}
