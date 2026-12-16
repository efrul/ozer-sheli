package io.github.efrul.ozersheli.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ExpressionsTest {
    private val scope = Scope.of(
        mapOf(
            "c" to mapOf("found" to true, "name" to "אמא", "count" to 0L),
            "s1" to mapOf("percent" to 15L, "ok" to true, "items" to listOf("חלב", "לחם")),
            "trigger" to mapOf("app" to "com.whatsapp"),
            "none" to null,
        ),
        EngineFixtures.NOW.withHour(22),
    )

    private fun test(text: String) = Expression.parse(text).test(scope)

    @Test
    fun `paths, comparisons and logic`() {
        assertTrue(test("c.found"))
        assertFalse(test("c.count"))
        assertFalse(test("none"))
        assertFalse(test("missing.field"))
        assertTrue(test("s1.percent < 20"))
        assertTrue(test("s1.percent >= 15 && s1.percent <= 15"))
        assertTrue(test("trigger.app == \"com.whatsapp\" && now.hour >= 22"))
        assertTrue(test("trigger.app != 'com.waze' or false"))
        assertTrue(test("not(s1.percent > 50)"))
        assertTrue(test("!c.count"))
        assertTrue(test("(c.found || none) and s1.ok == true"))
        assertTrue(test("\"חלב\" in s1.items"))
        assertTrue(test("s1.percent in [10, 15, 20]"))
        assertTrue(test("\"whats\" in trigger.app"))
        assertTrue(test("s1.items.0 == 'חלב' && s1.items.size == 2"))
        assertTrue(test("c.name == “אמא”"))
        assertTrue(test("none == null && -1 < 0"))
        assertTrue(test("'15' == s1.percent"))
    }

    @Test
    fun `not applies to one operand`() {
        assertTrue(test("!none"))
        assertFalse(test("!c.found"))
        assertTrue(test("!!c.found"))
        // `!a == b` is `(!a) == b`, as in Kotlin.
        assertTrue(test("!c.found == false"))
        assertTrue(test("!c.found || c.found"))
        assertFalse(test("!(c.found || none)"))
        assertTrue(test("not(c.found) == false"))
        assertTrue(test("s1.ok == !c.count"))
        assertTrue(test("!c.found or s1.percent in [10, 15]"))
    }

    @Test
    fun `references and errors`() {
        val expression = Expression.parse("c.found && s1.percent < 20 || trigger.app == 'x'")
        assertEquals(setOf("c", "s1", "trigger"), expression.references)
        assertEquals(listOf(listOf("c", "found"), listOf("s1", "percent"), listOf("trigger", "app")), expression.paths)
        assertEquals(5, assertThrows(ExpressionException::class.java) { Expression.parse("a == ") }.position)
        assertNotNull(Expression.check(""))
        assertNotNull(Expression.check("a = b"))
        assertNotNull(Expression.check("'open"))
        assertNotNull(Expression.check("a b"))
        assertNotNull(Expression.check("call(x)"))
        assertNotNull(Expression.check("a."))
        assertNull(Expression.check("not(a) && [1, 'b'] != b"))
    }
}
