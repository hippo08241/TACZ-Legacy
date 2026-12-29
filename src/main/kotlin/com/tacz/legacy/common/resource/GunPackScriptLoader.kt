package com.tacz.legacy.common.resource

import net.minecraft.util.ResourceLocation
import org.luaj.vm2.Globals
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaValue
import org.luaj.vm2.compiler.LuaC
import org.luaj.vm2.lib.BaseLib
import org.luaj.vm2.lib.Bit32Lib
import org.luaj.vm2.lib.OneArgFunction
import org.luaj.vm2.lib.PackageLib
import org.luaj.vm2.lib.ResourceFinder
import org.luaj.vm2.lib.StringLib
import org.luaj.vm2.lib.TableLib
import org.luaj.vm2.lib.jse.JseMathLib
import java.io.StringReader

/**
 * 加载一批枪包 Lua 脚本（上游 1.2.0-hotfix2 ScriptManager）。
 * 这批脚本共用一个运行环境，`require("<命名空间>_<路径>")` 只能引用同一批里的脚本。
 *
 * 脚本可能来自服务端同步的枪包，所以不提供 package、dofile、loadfile、load：
 * luaj 自带的 require 会按名字加载 Java 类和本地文件。
 */
internal class GunPackScriptLoader(sources: Map<ResourceLocation, String>, installLibraries: (Globals) -> Unit) {
    private val globals: Globals = secureGlobals()
    private val scripts: Map<ResourceLocation, Module> = sources.mapValues { (id, source) -> Module(moduleName(id), source) }
    private val modules: Map<String, List<Module>> = scripts.values.groupBy { it.name }

    init {
        installLibraries(globals)
        globals.set("require", object : OneArgFunction() {
            override fun call(arg: LuaValue): LuaValue {
                val name = arg.checkjstring()
                val candidates = modules[name] ?: throw LuaError("unregistered gun pack module '$name'")
                // 不同的资源 ID 可能对应同一个模块名（pack:one_a 与 pack_one:a）
                return candidates.singleOrNull()?.load() ?: throw LuaError("ambiguous gun pack module '$name'")
            }
        })
    }

    /** 执行脚本并返回它的表；同一脚本只执行一次。没有这个脚本时返回 null，加载失败时抛出 [LuaError] */
    internal fun load(id: ResourceLocation): LuaTable? = scripts[id]?.load()

    private inner class Module(val name: String, private val source: String) {
        private var loaded: LuaTable? = null
        private var attempted = false

        fun load(): LuaTable {
            loaded?.let { return it }
            if (attempted) {
                throw LuaError("loop or previous error loading module '$name'")
            }
            attempted = true
            return globals.load(StringReader(source), name).call().checktable().also { loaded = it }
        }
    }

    private companion object {
        fun moduleName(id: ResourceLocation): String = "${id.namespace}_${id.path}"

        fun secureGlobals(): Globals {
            val globals = Globals()
            globals.load(BaseLib())
            // luaj 3.0.1 的标准库要通过 package.loaded 注册，注册完再拿掉
            globals.load(PackageLib())
            globals.load(Bit32Lib())
            globals.load(TableLib())
            globals.load(StringLib())
            globals.load(JseMathLib())
            globals.finder = ResourceFinder { null }
            for (name in listOf("package", "require", "dofile", "loadfile", "load")) {
                globals.set(name, LuaValue.NIL)
            }
            LuaC.install(globals)
            return globals
        }
    }
}
