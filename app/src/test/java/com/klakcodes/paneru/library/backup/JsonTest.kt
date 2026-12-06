package com.klakcodes.paneru.library.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class JsonTest {

    @Test
    fun `values round trip`() {
        val value = linkedMapOf(
            "text" to "quote \" backslash \\ newline \n tab \t bell \u0007 kana パネル",
            "whole" to 1_700_000_000_123L,
            "negative" to -3L,
            "fraction" to 0.25,
            "yes" to true,
            "no" to false,
            "nothing" to null,
            "list" to listOf(1L, "two", listOf<Any?>(), mapOf<String, Any?>()),
        )
        assertEquals(value, Json.parse(Json.write(value)))
    }

    @Test
    fun `floats come back exactly`() {
        val floats = listOf(0f, 1f, 0.1f, 0.33333334f, 0.999f, 1e-7f, 0.123456789f)
        for (f in floats) {
            val back = (Json.parse(Json.write(listOf(f))) as List<*>)[0] as Number
            assertEquals(f, back.toFloat())
        }
    }

    @Test
    fun `whitespace and escapes are read`() {
        assertEquals(mapOf("a" to listOf("é/\b")), Json.parse(" {\n \"a\" : [ \"\\u00e9\\/\\b\" ] }\r\n"))
        assertEquals(1.5e3, Json.parse("1.5e3"))
        assertEquals(-0.5, Json.parse("-0.5"))
    }

    @Test
    fun `malformed JSON is refused`() {
        val bad = listOf(
            "", "{", "[1,]", "{\"a\":1,}", "{\"a\" 1}", "{a:1}", "'a'", "\"unfinished", "01", "1.", ".5", "+1",
            "tru", "nul", "[1] [2]", "{\"a\":1,\"a\":2}", "\"\\x\"", "\"\\u12\"", "\"tab\there\"", "NaN",
            "[".repeat(100) + "]".repeat(100),
        )
        for (text in bad) assertThrows("refuses: $text", Json.SyntaxException::class.java) { Json.parse(text) }
    }

    @Test
    fun `non-finite numbers can't be written`() {
        assertThrows(IllegalArgumentException::class.java) { Json.write(listOf(Float.NaN)) }
        assertThrows(IllegalArgumentException::class.java) { Json.write(listOf(Double.POSITIVE_INFINITY)) }
    }
}
