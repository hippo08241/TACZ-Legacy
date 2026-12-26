package com.tacz.legacy.api.modifier

import net.minecraft.util.text.ITextComponent
import org.apache.logging.log4j.LogManager
import org.luaj.vm2.Globals
import org.luaj.vm2.LuaClosure
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaNumber
import org.luaj.vm2.LuaValue
import org.luaj.vm2.compiler.LuaC
import org.luaj.vm2.lib.BaseLib
import org.luaj.vm2.lib.Bit32Lib
import org.luaj.vm2.lib.PackageLib
import org.luaj.vm2.lib.StringLib
import org.luaj.vm2.lib.TableLib
import org.luaj.vm2.lib.jse.JseMathLib
import java.io.StringReader
import java.util.Locale
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

public data class Modifier(
    val addend: Double = 0.0,
    val percent: Double = 0.0,
    val multiplier: Double = 1.0,
    val function: String? = null,
)

public class CacheValue<T>(public var value: T)

public abstract class JsonProperty<T>(private var value: T?) {
    protected val componentList: MutableList<ITextComponent> = mutableListOf()

    public fun getValue(): T? = value

    public fun setValue(value: T?): Unit {
        this.value = value
    }

    public fun getComponents(): List<ITextComponent> = componentList.toList()

    public abstract fun initComponents()
}

public interface IAttachmentModifier<T, K> {
    public fun getId(): String

    public fun getOptionalFields(): String = ""

    public fun readJson(json: String): JsonProperty<T>

    public fun initCache(defaultValue: K): CacheValue<K>

    public fun eval(modifiedValues: List<T>, cache: CacheValue<K>): Unit
}

public class ParameterizedCache<T> private constructor(
    modifiers: List<Modifier>,
    private val defaultValue: T,
) {
    private val scripts: List<String>
    private val addend: Double
    private val percent: Double
    private val multiplier: Double

    init {
        var addendAccumulator = 0.0
        var percentAccumulator = 1.0
        var multiplierAccumulator = 1.0
        val scriptAccumulator = mutableListOf<String>()
        modifiers.forEach { modifier ->
            addendAccumulator += modifier.addend
            percentAccumulator += modifier.percent
            multiplierAccumulator *= modifier.multiplier.coerceAtLeast(0.0)
            if (!modifier.function.isNullOrBlank()) {
                scriptAccumulator += modifier.function
            }
        }
        addend = addendAccumulator
        percent = percentAccumulator
        multiplier = multiplierAccumulator
        scripts = scriptAccumulator.toList()
    }

    public fun getDefaultValue(): T = defaultValue

    public fun eval(input: Double): Double {
        var value = (input + addend) * percent.coerceAtLeast(0.0) * multiplier
        scripts.forEach { function ->
            value = ModifierEvaluator.functionEval(value, input, function)
        }
        return value
    }

    public fun eval(input: Double, extraAddend: Double, extraPercent: Double, extraMultiplier: Double): Double {
        var value = (input + addend + extraAddend) * (percent + extraPercent).coerceAtLeast(0.0) * multiplier * extraMultiplier.coerceAtLeast(0.0)
        scripts.forEach { function ->
            value = ModifierEvaluator.functionEval(value, input, function)
        }
        return value
    }

    public companion object {
        @JvmStatic
        public fun <T> of(defaultValue: T): ParameterizedCache<T> = ParameterizedCache(emptyList(), defaultValue)

        @JvmStatic
        public fun <T> of(modifiers: List<Modifier>, defaultValue: T): ParameterizedCache<T> = ParameterizedCache(modifiers, defaultValue)
    }
}

public class ParameterizedCachePair<L, R> private constructor(
    private val leftCache: ParameterizedCache<L>,
    private val rightCache: ParameterizedCache<R>,
) {
    public fun left(): ParameterizedCache<L> = leftCache

    public fun right(): ParameterizedCache<R> = rightCache

    public companion object {
        @JvmStatic
        public fun <L, R> of(defaultLeft: L, defaultRight: R): ParameterizedCachePair<L, R> =
            ParameterizedCachePair(ParameterizedCache.of(defaultLeft), ParameterizedCache.of(defaultRight))

        @JvmStatic
        public fun <L, R> of(
            left: List<Modifier>,
            right: List<Modifier>,
            defaultLeft: L,
            defaultRight: R,
        ): ParameterizedCachePair<L, R> = ParameterizedCachePair(
            ParameterizedCache.of(left, defaultLeft),
            ParameterizedCache.of(right, defaultRight),
        )
    }
}

public object ModifierEvaluator {

    @JvmStatic
    public fun eval(modifier: Modifier, defaultValue: Double): Double = eval(listOf(modifier), defaultValue)

    @JvmStatic
    public fun eval(modifiers: List<Modifier>, defaultValue: Double): Double {
        var addend = defaultValue
        var percent = 1.0
        var multiplier = 1.0
        modifiers.forEach { modifier ->
            addend += modifier.addend
            percent += modifier.percent
            multiplier *= modifier.multiplier.coerceAtLeast(0.0)
        }
        var value = addend * percent.coerceAtLeast(0.0) * multiplier
        modifiers.forEach { modifier ->
            if (!modifier.function.isNullOrBlank()) {
                value = functionEval(value, defaultValue, modifier.function)
            }
        }
        return value
    }

    @JvmStatic
    public fun eval(modified: List<Boolean>, defaultValue: Boolean): Boolean {
        return if (defaultValue) {
            modified.all { it }
        } else {
            modified.any { it }
        }
    }

    @JvmStatic
    public fun functionEval(value: Double, defaultValue: Double, script: String): Double =
        AttachmentScriptSandbox.eval(script, value, defaultValue)
}

/**
 * 配件属性修改的 `function`（Lua 表达式），与上游 1.2.0 AttachmentScriptManager 一致：
 * - 只开放 base / bit32 / table / string / math，去掉 load、dofile 等动态加载入口；
 *   不提供 package、io、os、luajava、debug、coroutine。配件数据会从服务端同步到客户端，
 *   不能让服务端下发的脚本访问 Java 或文件系统。
 * - 每段脚本只编译一次；执行时串行，每次先清空 y，脚本没写 y 时返回原值。
 */
internal object AttachmentScriptSandbox {
    private val LOGGER = LogManager.getLogger("TACZ-Legacy/AttachmentScript")
    private val UNSAFE_GLOBALS: Array<String> = arrayOf(
        "collectgarbage", "dofile", "loadfile", "load", "print", "getmetatable",
        // luaj 3.0.1 的标准库要通过 package.loaded 注册，所以先加载 PackageLib，注册完再拿掉；
        // require 能按类名加载 Java 类，必须去掉
        "package", "require",
    )
    private val GLOBALS: Globals = secureGlobals()
    private val COMPILED: MutableMap<String, Optional<LuaClosure>> = ConcurrentHashMap()
    private val REPORTED: MutableSet<String> = ConcurrentHashMap.newKeySet()

    internal fun eval(script: String, value: Double, defaultValue: Double): Double {
        val normalized = script.lowercase(Locale.ENGLISH)
        val function = COMPILED.computeIfAbsent(normalized) { Optional.ofNullable(compile(it)) }.orElse(null) ?: return value
        synchronized(GLOBALS) {
            GLOBALS.rawset("x", LuaValue.valueOf(value))
            GLOBALS.rawset("r", LuaValue.valueOf(defaultValue))
            GLOBALS.rawset("y", LuaValue.NIL)
            return try {
                function.call()
                val result = GLOBALS.rawget("y")
                if (result is LuaNumber) result.todouble() else value
            } catch (e: LuaError) {
                report(normalized, "Failed to execute attachment modifier function", e)
                value
            } catch (e: RuntimeException) {
                report(normalized, "Failed to execute attachment modifier function", e)
                value
            }
        }
    }

    private fun compile(script: String): LuaClosure? {
        if (script.isBlank()) {
            return null
        }
        return try {
            synchronized(GLOBALS) {
                LuaClosure(GLOBALS.compilePrototype(StringReader(script), "attachment_modifier"), GLOBALS)
            }
        } catch (e: Exception) {
            report(script, "Failed to compile attachment modifier function", e)
            null
        }
    }

    /** 同一段脚本只记录一次，避免物品提示每帧刷屏。 */
    private fun report(script: String, message: String, error: Throwable) {
        if (REPORTED.add(script)) {
            LOGGER.warn("{}: {} ({})", message, script, error.message)
        }
    }

    private fun secureGlobals(): Globals {
        val globals = Globals()
        globals.load(BaseLib())
        globals.load(PackageLib())
        globals.load(Bit32Lib())
        globals.load(TableLib())
        globals.load(StringLib())
        globals.load(JseMathLib())
        UNSAFE_GLOBALS.forEach { name -> globals.set(name, LuaValue.NIL) }
        LuaC.install(globals)
        return globals
    }
}
