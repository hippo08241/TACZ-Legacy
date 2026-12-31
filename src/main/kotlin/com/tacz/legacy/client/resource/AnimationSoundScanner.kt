package com.tacz.legacy.client.resource

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader

/**
 * 只读出动画文件里用到的声音，不建立动画数据。
 * 声音清单要在读取枪包时确定，而动画本身在枪第一次使用时才读取。
 */
internal object AnimationSoundScanner {
    internal class Sound(val animation: String, val time: String, val effect: String)

    /** 一个动画都没有时返回 null */
    fun scan(json: String): List<Sound>? {
        val reader = JsonReader(StringReader(json)).apply { isLenient = true }
        val sounds = ArrayList<Sound>()
        var animations = 0
        reader.members { name ->
            if (name != "animations") {
                return@members false
            }
            reader.members { animation ->
                animations++
                reader.members members@{ key ->
                    if (key != "sound_effects") {
                        return@members false
                    }
                    reader.members { time ->
                        reader.members members@{ field ->
                            if (field != "effect" || reader.peek() != JsonToken.STRING) {
                                return@members false
                            }
                            sounds += Sound(animation, time, reader.nextString())
                            true
                        }
                    }
                }
            }
            true
        }
        return sounds.takeIf { animations > 0 }
    }

    /** 逐个读取对象的成员；[read] 返回 false 表示没有读取它的值。当前位置不是对象时跳过，返回 true */
    private inline fun JsonReader.members(read: (String) -> Boolean): Boolean {
        if (peek() != JsonToken.BEGIN_OBJECT) {
            skipValue()
            return true
        }
        beginObject()
        while (hasNext()) {
            if (!read(nextName())) {
                skipValue()
            }
        }
        endObject()
        return true
    }
}
