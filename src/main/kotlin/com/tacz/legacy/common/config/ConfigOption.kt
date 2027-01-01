package com.tacz.legacy.common.config

import io.netty.buffer.ByteBuf
import net.minecraftforge.common.config.Configuration
import net.minecraftforge.fml.common.network.ByteBufUtils
import kotlin.reflect.KMutableProperty1

/**
 * 설정 항목 하나: 파일의 키·분류·설명과, 값을 담는 객체(…ConfigValues)의 속성.
 * 기본값은 값 객체의 기본값을 그대로 쓴다 — 기본값을 한 곳에만 적기 위해서다.
 * 같은 정의로 파일 읽기와 네트워크 동기화(서버 설정)를 모두 처리한다.
 */
internal sealed class ConfigOption<V : Any, T>(
    internal val key: String,
    internal val category: String,
    internal val comment: String,
) {
    /** 설정 화면의 번역 키에 쓰는 분류. 여러 분류가 같은 항목을 되풀이하면 번역을 함께 쓴다 */
    internal open val translationCategory: String get() = category

    /** 파일에서 읽어 [target]에 넣는다. 파일에 없는 항목은 [defaults]의 값으로 추가된다. */
    internal abstract fun load(cfg: Configuration, target: V, defaults: V)

    internal abstract fun write(buf: ByteBuf, source: V)

    internal abstract fun read(buf: ByteBuf, target: V)

    internal abstract fun copy(from: V, to: V)
}

/** 값 객체의 속성 하나에 그대로 대응하는 항목 */
internal sealed class PropertyOption<V : Any, T>(
    key: String,
    category: String,
    comment: String,
    internal val property: KMutableProperty1<V, T>,
) : ConfigOption<V, T>(key, category, comment) {
    override fun copy(from: V, to: V): Unit = property.set(to, property.get(from))
}

/** 값 객체 안에 들어 있는 또 다른 값 객체([select])의 항목 */
internal class NestedOption<V : Any, P : Any, T>(
    private val option: ConfigOption<P, T>,
    override val translationCategory: String,
    private val select: (V) -> P,
) : ConfigOption<V, T>(option.key, option.category, option.comment) {
    override fun load(cfg: Configuration, target: V, defaults: V): Unit = option.load(cfg, select(target), select(defaults))

    override fun write(buf: ByteBuf, source: V): Unit = option.write(buf, select(source))

    override fun read(buf: ByteBuf, target: V): Unit = option.read(buf, select(target))

    override fun copy(from: V, to: V): Unit = option.copy(select(from), select(to))
}

internal class BooleanOption<V : Any>(
    key: String,
    category: String,
    comment: String,
    property: KMutableProperty1<V, Boolean>,
) : PropertyOption<V, Boolean>(key, category, comment, property) {
    override fun load(cfg: Configuration, target: V, defaults: V) {
        property.set(target, cfg.getBoolean(key, category, property.get(defaults), comment))
    }

    /** 값을 바꾸고 파일의 항목에도 반영한다(저장은 호출한 쪽에서). */
    internal fun store(cfg: Configuration, target: V, defaults: V, value: Boolean) {
        property.set(target, value)
        cfg.get(category, key, property.get(defaults)).set(value)
    }

    override fun write(buf: ByteBuf, source: V) {
        buf.writeBoolean(property.get(source))
    }

    override fun read(buf: ByteBuf, target: V) {
        property.set(target, buf.readBoolean())
    }
}

internal class IntOption<V : Any>(
    key: String,
    category: String,
    comment: String,
    property: KMutableProperty1<V, Int>,
    private val min: Int,
    private val max: Int,
) : PropertyOption<V, Int>(key, category, comment, property) {
    override fun load(cfg: Configuration, target: V, defaults: V) {
        property.set(target, cfg.getInt(key, category, property.get(defaults), min, max, comment))
    }

    override fun write(buf: ByteBuf, source: V) {
        buf.writeInt(property.get(source))
    }

    override fun read(buf: ByteBuf, target: V) {
        property.set(target, buf.readInt())
    }
}

/** 파일에는 float로 저장되고(기존 파일 형식 유지) 값 객체에는 double로 담기는 항목 */
internal class FloatOption<V : Any>(
    key: String,
    category: String,
    comment: String,
    property: KMutableProperty1<V, Double>,
    private val min: Float,
    private val max: Float,
) : PropertyOption<V, Double>(key, category, comment, property) {
    override fun load(cfg: Configuration, target: V, defaults: V) {
        property.set(target, cfg.getFloat(key, category, property.get(defaults).toFloat(), min, max, comment).toDouble())
    }

    override fun write(buf: ByteBuf, source: V) {
        buf.writeDouble(property.get(source))
    }

    override fun read(buf: ByteBuf, target: V) {
        property.set(target, buf.readDouble())
    }
}

internal class StringOption<V : Any>(
    key: String,
    category: String,
    comment: String,
    property: KMutableProperty1<V, String>,
) : PropertyOption<V, String>(key, category, comment, property) {
    override fun load(cfg: Configuration, target: V, defaults: V) {
        property.set(target, cfg.getString(key, category, property.get(defaults), comment))
    }

    override fun write(buf: ByteBuf, source: V) {
        ByteBufUtils.writeUTF8String(buf, property.get(source))
    }

    override fun read(buf: ByteBuf, target: V) {
        property.set(target, ByteBufUtils.readUTF8String(buf))
    }
}

/** 정해진 값 가운데 하나를 고르는 항목. 파일에는 [id]로 적고, 모르는 값이 적혀 있으면 기본값을 쓴다 */
internal class ChoiceOption<V : Any, E : Any>(
    key: String,
    category: String,
    comment: String,
    property: KMutableProperty1<V, E>,
    private val choices: List<E>,
    private val id: (E) -> String,
) : PropertyOption<V, E>(key, category, comment, property) {
    override fun load(cfg: Configuration, target: V, defaults: V) {
        val default = property.get(defaults)
        val text = cfg.getString(key, category, id(default), comment, choices.map(id).toTypedArray())
        property.set(target, choices.firstOrNull { id(it).equals(text.trim(), ignoreCase = true) } ?: default)
    }

    override fun write(buf: ByteBuf, source: V) {
        ByteBufUtils.writeUTF8String(buf, id(property.get(source)))
    }

    override fun read(buf: ByteBuf, target: V) {
        val text = ByteBufUtils.readUTF8String(buf)
        choices.firstOrNull { id(it) == text }?.let { property.set(target, it) }
    }
}

internal class StringListOption<V : Any>(
    key: String,
    category: String,
    comment: String,
    property: KMutableProperty1<V, List<String>>,
) : PropertyOption<V, List<String>>(key, category, comment, property) {
    override fun load(cfg: Configuration, target: V, defaults: V) {
        property.set(target, cfg.getStringList(key, category, property.get(defaults).toTypedArray(), comment).toList())
    }

    override fun write(buf: ByteBuf, source: V) {
        val values = property.get(source)
        ByteBufUtils.writeVarInt(buf, values.size, 5)
        values.forEach { ByteBufUtils.writeUTF8String(buf, it) }
    }

    override fun read(buf: ByteBuf, target: V) {
        val size = ByteBufUtils.readVarInt(buf, 5).coerceIn(0, MAX_SYNCED_LIST_SIZE)
        property.set(target, List(size) { ByteBufUtils.readUTF8String(buf) })
    }

    private companion object {
        const val MAX_SYNCED_LIST_SIZE: Int = 4096
    }
}
