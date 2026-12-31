package com.tacz.legacy.client.resource

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.mixin.minecraft.client.DynamicTextureAccessor
import java.awt.color.ColorSpace
import java.awt.image.BufferedImage
import java.awt.image.ComponentColorModel
import java.awt.image.DataBuffer
import java.awt.image.DataBufferByte
import java.awt.image.PixelInterleavedSampleModel
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.client.renderer.texture.TextureUtil
import net.minecraft.client.resources.IResourceManager
import net.minecraft.util.ResourceLocation

/** 解码后的图片，像素为 ARGB */
internal class DecodedImage(val width: Int, val height: Int, val pixels: IntArray) {
    internal companion object {
        fun of(image: BufferedImage): DecodedImage = DecodedImage(image.width, image.height, argb(image))

        /** 与 BufferedImage.getRGB 结果相同；枪包里的 PNG 几乎都是 8 位 RGB(A)，这种直接取字节，不必逐个像素换算颜色 */
        internal fun argb(image: BufferedImage): IntArray = directBytes(image) ?: image.getRGB(0, 0, image.width, image.height, null, 0, image.width)

        private fun directBytes(image: BufferedImage): IntArray? {
            val color = image.colorModel as? ComponentColorModel ?: return null
            val layout = image.raster.sampleModel as? PixelInterleavedSampleModel ?: return null
            val buffer = image.raster.dataBuffer as? DataBufferByte ?: return null
            val bands = layout.numBands
            if (color.transferType != DataBuffer.TYPE_BYTE || color.colorSpace !== ColorSpace.getInstance(ColorSpace.CS_sRGB) ||
                (bands != 3 && bands != 4) || (bands == 4) != color.hasAlpha() || color.isAlphaPremultiplied ||
                color.componentSize.any { it != 8 } || buffer.numBanks != 1 || image.raster.parent != null
            ) {
                return null
            }
            val data = buffer.data
            val (red, green, blue) = layout.bandOffsets
            val alpha = if (bands == 4) layout.bandOffsets[3] else -1
            val pixels = IntArray(image.width * image.height)
            var index = 0
            for (y in 0 until image.height) {
                var offset = buffer.offset + y * layout.scanlineStride
                repeat(image.width) {
                    val a = if (alpha < 0) 0xFF else data[offset + alpha].toInt() and 0xFF
                    pixels[index++] = (a shl 24) or ((data[offset + red].toInt() and 0xFF) shl 16) or
                        ((data[offset + green].toInt() and 0xFF) shl 8) or (data[offset + blue].toInt() and 0xFF)
                    offset += layout.pixelStride
                }
            }
            return pixels
        }
    }
}

/**
 * 枪包里的一张贴图：第一次绑定时才读取并上传，没用到的贴图不占内存和显存。
 * [prepare] 可以在后台线程提前解码；上传只能在渲染线程进行。
 */
internal class PackTexture private constructor(
    /** 绑定用的位置 */
    val location: ResourceLocation,
    private val asset: PackAsset,
    /** 解码后的处理，例如缩成物品格子大小 */
    private val process: (BufferedImage) -> BufferedImage,
) : AbstractTexture() {
    @Volatile
    private var decoded: LazyAsset<DecodedImage>? = LazyAsset("texture $asset", ::decode)
    private var uploaded: DynamicTexture? = null
    private var released = false
    private var failed = false

    private fun decode(): DecodedImage {
        // 直接从内存读取；ImageIO 默认会先把数据写进临时文件
        val image = MemoryCacheImageInputStream(ByteArrayInputStream(asset.readBytes())).let(ImageIO::read)
        return DecodedImage.of(process(requireNotNull(image) { "not an image" }))
    }

    fun prepare() {
        decoded?.get()
    }

    /** 资源管理器重载时会调用；内容与资源包无关 */
    override fun loadTexture(resourceManager: IResourceManager) = Unit

    override fun getGlTextureId(): Int {
        if (uploaded == null && !released && !failed) {
            uploaded = upload()
            failed = uploaded == null
            decoded = null
        }
        return uploaded?.glTextureId ?: if (failed) TextureUtil.MISSING_TEXTURE.glTextureId else -1
    }

    private fun upload(): DynamicTexture? {
        val image = decoded?.get() ?: return null
        val texture = DynamicTexture(image.width, image.height)
        image.pixels.copyInto(texture.textureData)
        texture.updateDynamicTexture()
        // 已经上传到显卡，之后不会再改；DynamicTexture 却一直留着全部像素，所以丢掉
        (texture as DynamicTextureAccessor).`tacz$setTextureData`(IntArray(0))
        // 之后直接绑定真正的贴图
        Minecraft.getMinecraft().textureManager.loadTexture(location, texture)
        return texture
    }

    /** 重新读取枪包之前调用：删除贴图；还没读取的不再读取 */
    fun release() {
        if (uploaded == null) {
            failed = false
            released = true
            decoded = null
        }
        Minecraft.getMinecraft().textureManager.deleteTexture(location)
    }

    internal companion object {
        private var nextId = 0

        fun register(name: String, asset: PackAsset, process: (BufferedImage) -> BufferedImage = { it }): PackTexture {
            val location = ResourceLocation(TACZLegacy.MOD_ID, "$name/${nextId++}")
            return PackTexture(location, asset, process).also { Minecraft.getMinecraft().textureManager.loadTexture(location, it) }
        }
    }
}
