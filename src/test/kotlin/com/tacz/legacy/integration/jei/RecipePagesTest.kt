package com.tacz.legacy.integration.jei

import org.junit.Assert.assertEquals
import org.junit.Test

/** JEI는 제작법을 지울 수 없어서, 팩을 다시 읽을 때마다 새로 등록하면 숨긴 페이지가 계속 쌓인다 */
class RecipePagesTest {
    private val pages = RecipePages<String>()
    private var generation = 0

    /** 다시 읽은 것처럼 내용(키)은 같고 객체는 새로 만든 페이지들로 바꾸고, JEI에 한 일을 돌려준다 */
    private fun show(vararg names: String): List<String> {
        generation++
        val calls = ArrayList<String>()
        pages.show(names.associateWith { "$it$generation" }, { calls += "add $it" }, { calls += "hide $it" }, { calls += "unhide $it" })
        return calls
    }

    @Test
    fun `reloading the same recipes registers nothing`() {
        assertEquals(listOf("add a1", "add b1"), show("a", "b"))
        repeat(3) { assertEquals(emptyList<String>(), show("a", "b")) }
    }

    @Test
    fun `a recipe that comes back is shown again instead of registered again`() {
        show("a", "b")
        assertEquals(listOf("hide b1", "add c2"), show("a", "c"))
        assertEquals(listOf("hide c2", "unhide b1"), show("a", "b"))
        assertEquals(listOf("hide b1", "unhide c2"), show("a", "c"))
    }
}
