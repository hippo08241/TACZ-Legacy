package com.tacz.legacy.api.modifier

import org.junit.Assert.assertEquals
import org.junit.Test

/** 配件 function 脚本沙箱：与上游 AttachmentScriptManager 相同的可用范围与求值规则。 */
class AttachmentScriptSandboxTest {
    private fun eval(script: String, x: Double = 10.0, r: Double = 1.0): Double = ModifierEvaluator.functionEval(x, r, script)

    @Test
    fun `default pack style expressions evaluate with x and r`() {
        val script = "if (x > 20) then y = r + 5 else y = x * 3 end"
        assertEquals(30.0, eval(script, x = 10.0), 0.0)
        assertEquals(6.0, eval(script, x = 30.0), 0.0)
        assertEquals(5.0, eval("y = math.max(x, 5)", x = 2.0), 0.0)
        // 上游先把脚本转成小写
        assertEquals(20.0, eval("Y = X * 2"), 0.0)
    }

    @Test
    fun `missing y returns the input instead of a stale result`() {
        assertEquals(7.0, eval("y = 7"), 0.0)
        assertEquals(10.0, eval("z = 1"), 0.0)
    }

    @Test
    fun `java, filesystem and dynamic loading are not reachable`() {
        listOf("luajava", "os", "io", "package", "require", "debug", "coroutine", "load", "loadfile", "dofile", "collectgarbage", "getmetatable", "print")
            .forEach { name -> assertEquals(name, 1.0, eval("if $name == nil then y = 1 else y = 0 end"), 0.0) }
        // 试图调用时只会失败并返回原值
        assertEquals(10.0, eval("y = luajava.bindclass('java.lang.system'):currenttimemillis()"), 0.0)
        assertEquals(10.0, eval("y = os.time()"), 0.0)
    }

    @Test
    fun `broken scripts fall back to the input value`() {
        assertEquals(10.0, eval("y = ("), 0.0)
        assertEquals(10.0, eval("error('boom')"), 0.0)
        assertEquals(10.0, eval("y = 'text'"), 0.0)
    }

    @Test
    fun `modifier evaluation applies functions after the arithmetic`() {
        val modifier = Modifier(addend = 2.0, function = "if (x > 2) then y = x + 2 else y = x end")
        assertEquals(8.0, ModifierEvaluator.eval(modifier, 4.0), 0.0)
        assertEquals(1.0, ModifierEvaluator.eval(Modifier(function = "y = 1"), 9.0), 0.0)
    }
}
