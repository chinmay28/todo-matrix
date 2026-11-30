package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class JsonTest {
    @Test
    fun refusesWhatJsonParseRefuses() {
        for (bad in listOf("", "not json", "{", "[1,]", "{\"a\":1,}", "'a'", "01", "1.", ".5", "+1", "{a:1}", "\"\u0001\"", "\"\\x\"", "nul", "[1] 2", "\uFEFF{}")) {
            try {
                Json.parse(bad)
                fail("parsed $bad")
            } catch (_: Json.ParseException) {
            }
        }
    }

    @Test
    fun readsWhatJsonParseReads() {
        assertNull(Json.parse(" null "))
        assertEquals(42.0, Json.parse("42"))
        assertEquals(-1.5e3, Json.parse("-1.5E+3"))
        assertEquals(listOf(true, false, null), Json.parse("[true,false,null]"))
        assertEquals("a\"\\/\b\u000C\n\r\t\u00e9\ud83c\udf89", Json.parse("\"a\\\"\\\\\\/\\b\\f\\n\\r\\t\\u00E9\\ud83c\\udf89\""))
        val m = Json.parse("""{"b":1,"a":2,"b":3}""") as Map<*, *>
        assertEquals(listOf("b", "a"), m.keys.toList())
        assertEquals(3.0, m["b"])
    }

    @Test
    fun writesWhatJsonStringifyWrites() {
        assertEquals("""{"a":[1,"x",null,true],"b":{}}""", Json.stringify(linkedMapOf("a" to listOf(1, "x", null, true), "b" to emptyMap<String, Any>())))
        assertEquals("{\n  \"a\": [\n    1\n  ],\n  \"b\": []\n}", Json.stringify(linkedMapOf("a" to listOf(1.0), "b" to emptyList<Any>()), 2))
        assertEquals("\"\\u0000\\u001f \\\" \\\\ / \u2028 \\ud800 \ud83c\udf89\"", Json.stringify("\u0000\u001f \" \\ / \u2028 \ud800 \ud83c\udf89"))
        assertEquals("1.5", Json.stringify(1.5))
    }
}
