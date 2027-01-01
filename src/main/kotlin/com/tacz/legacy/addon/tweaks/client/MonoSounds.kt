package com.tacz.legacy.addon.tweaks.client

import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.client.audio.TACZAudioProbeStatus
import com.tacz.legacy.client.audio.TACZAudioRuntime
import net.minecraft.client.Minecraft
import net.minecraft.client.audio.Sound
import net.minecraft.entity.Entity
import net.minecraft.util.ResourceLocation
import paulscode.sound.ICodec
import paulscode.sound.SoundBuffer
import paulscode.sound.SoundSystemConfig
import paulscode.sound.SoundSystemException
import java.net.URL
import javax.sound.sampled.AudioFormat

/**
 * 把立体声的枪声混成单声道：OpenAL 不给立体声音源定位，别人的枪声就听不出方向。
 *
 * 1.12 的声音系统按扩展名选择解码器，并且以文件名缓存解码结果。这里给同一个文件用 `.taczmono` 的名字，
 * 由 [Codec] 用原来的 ogg 解码器解码后再混合，不影响按原名播放的声音。
 */
internal object MonoSounds {
    private const val EXTENSION: String = "taczmono"
    const val SUFFIX: String = ".$EXTENSION"

    private val registered: Boolean by lazy {
        try {
            SoundSystemConfig.setCodec(EXTENSION, Codec::class.java)
            true
        } catch (_: SoundSystemException) {
            false
        }
    }

    /** 别人的枪声、音源在枪包里（只有枪包的文件能用另一个名字打开） */
    @JvmStatic
    fun appliesTo(entity: Entity?, id: ResourceLocation): Boolean =
        Tweaks.isOn { monoConversion } && entity !== Minecraft.getMinecraft().player &&
            TACZAudioRuntime.getManifest().entries[id]?.probeStatus == TACZAudioProbeStatus.SUPPORTED_OGG_VORBIS

    /** 播放 [id] 的单声道版本；解码器不可用时照常播放 */
    @JvmStatic
    fun sound(id: ResourceLocation): Sound {
        val mono = registered
        return object : Sound(id.toString(), 1f, 1f, 1, Type.FILE, false) {
            override fun getSoundAsOggLocation(): ResourceLocation =
                if (mono) ResourceLocation(soundLocation.namespace, "sounds/${soundLocation.path}$SUFFIX") else super.getSoundAsOggLocation()
        }
    }

    /** 左右声道取平均；8 位与 16 位以外或已经是单声道时原样返回 */
    internal fun mix(data: ByteArray, format: AudioFormat): Pair<ByteArray, AudioFormat> {
        val bytes = format.sampleSizeInBits / 8
        if (format.channels != 2 || bytes !in 1..2) {
            return data to format
        }
        val frames = data.size / (bytes * 2)
        val mixed = ByteArray(frames * bytes)
        for (frame in 0 until frames) {
            val at = frame * bytes * 2
            val value = (sample(data, at, bytes, format) + sample(data, at + bytes, bytes, format)) / 2
            if (bytes == 1) {
                mixed[frame] = value.toByte()
            } else {
                val low = frame * 2 + if (format.isBigEndian) 1 else 0
                mixed[low] = value.toByte()
                mixed[low xor 1] = (value shr 8).toByte()
            }
        }
        return mixed to AudioFormat(format.sampleRate, format.sampleSizeInBits, 1, format.encoding != AudioFormat.Encoding.PCM_UNSIGNED, format.isBigEndian)
    }

    private fun sample(data: ByteArray, at: Int, bytes: Int, format: AudioFormat): Int {
        if (bytes == 1) {
            return if (format.encoding == AudioFormat.Encoding.PCM_UNSIGNED) data[at].toInt() and 0xFF else data[at].toInt()
        }
        val low = at + if (format.isBigEndian) 1 else 0
        return (data[low].toInt() and 0xFF) or (data[if (format.isBigEndian) at else at + 1].toInt() shl 8)
    }

    /** 由声音系统用反射创建 */
    class Codec : ICodec {
        private val ogg: ICodec = requireNotNull(SoundSystemConfig.getCodec("sound.ogg")) { "No ogg codec" }

        private fun mixed(buffer: SoundBuffer?): SoundBuffer? {
            val (data, format) = mix(buffer?.audioData ?: return buffer, buffer.audioFormat)
            return SoundBuffer(data, format)
        }

        override fun reverseByteOrder(reverse: Boolean): Unit = ogg.reverseByteOrder(reverse)
        override fun initialize(url: URL): Boolean = ogg.initialize(url)
        override fun initialized(): Boolean = ogg.initialized()
        override fun read(): SoundBuffer? = mixed(ogg.read())
        override fun readAll(): SoundBuffer? = mixed(ogg.readAll())
        override fun endOfStream(): Boolean = ogg.endOfStream()
        override fun cleanup(): Unit = ogg.cleanup()
        override fun getAudioFormat(): AudioFormat? = ogg.audioFormat?.let { mix(ByteArray(0), it).second }
    }
}
