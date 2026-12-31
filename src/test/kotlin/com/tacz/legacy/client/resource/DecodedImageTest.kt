package com.tacz.legacy.client.resource

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random
import javax.imageio.ImageIO
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DecodedImageTest {
    private fun random(type: Int): BufferedImage {
        val random = Random(1L)
        return BufferedImage(37, 19, type).apply {
            for (y in 0 until height) for (x in 0 until width) setRGB(x, y, random.nextInt())
        }
    }

    private fun assertSameAsGetRgb(name: String, image: BufferedImage) =
        assertArrayEquals(name, image.getRGB(0, 0, image.width, image.height, null, 0, image.width), DecodedImage.argb(image))

    @Test
    fun `pixels match getRGB for every kind of png`() {
        val types = mapOf(
            "argb" to BufferedImage.TYPE_INT_ARGB,
            "rgb" to BufferedImage.TYPE_INT_RGB,
            "4 byte" to BufferedImage.TYPE_4BYTE_ABGR,
            "3 byte" to BufferedImage.TYPE_3BYTE_BGR,
            "premultiplied" to BufferedImage.TYPE_4BYTE_ABGR_PRE,
            "indexed" to BufferedImage.TYPE_BYTE_INDEXED,
            "gray" to BufferedImage.TYPE_BYTE_GRAY,
            "gray 16 bit" to BufferedImage.TYPE_USHORT_GRAY,
            "black and white" to BufferedImage.TYPE_BYTE_BINARY,
        )
        for ((name, type) in types) {
            val image = random(type)
            assertSameAsGetRgb(name, image)
            val png = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
            assertSameAsGetRgb("$name png", ImageIO.read(ByteArrayInputStream(png)))
        }
    }

    @Test
    fun `sub images use the slow path`() {
        val image = random(BufferedImage.TYPE_4BYTE_ABGR).apply { setRGB(3, 4, Color.RED.rgb) }
        assertSameAsGetRgb("sub image", image.getSubimage(3, 4, 11, 7))
    }

    @Test
    fun `every texture of the default pack matches getRGB`() {
        val textures = File("src/main/resources/assets/tacz/custom/tacz_default_gun/assets/tacz/textures")
            .walkTopDown().filter { it.extension == "png" }.toList()
        assertTrue(textures.size > 100)
        textures.parallelStream().forEach { assertSameAsGetRgb(it.path, ImageIO.read(it)) }
    }
}
