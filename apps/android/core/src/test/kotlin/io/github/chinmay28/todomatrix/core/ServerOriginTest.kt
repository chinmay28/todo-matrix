package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerOriginTest {
    private fun parse(s: String) = ServerOrigin.parse(s).getOrThrow().toString()

    @Test
    fun readsWhatPeopleType() {
        assertEquals("http://pi.local:8688", parse("pi.local"))
        assertEquals("http://192.168.1.20:8688", parse(" 192.168.1.20 "))
        assertEquals("http://192.168.1.20:9000", parse("192.168.1.20:9000"))
        assertEquals("http://pi.local", parse("http://pi.local"))
        assertEquals("https://todo.example.com", parse("https://Todo.Example.com/some/path?x#y"))
        assertEquals("https://pi.tail1234.ts.net:8443", parse("https://pi.tail1234.ts.net:8443"))
        assertEquals("http://[fe80::1]:8688", parse("[fe80::1]"))
    }

    @Test
    fun refusesWhatIsNotAServer() {
        for (bad in listOf("", "   ", "ftp://x", "https://user:pw@x", "http://", "http://a b")) {
            assertTrue(bad, ServerOrigin.parse(bad).isFailure)
        }
    }

    @Test
    fun containsOnlyItself() {
        val o = ServerOrigin.parse("https://todo.example.com").getOrThrow()
        assertTrue(o.contains("https://todo.example.com/#add=do"))
        assertTrue(o.contains("https://TODO.example.com:443/assets/x.js"))
        assertFalse(o.contains("http://todo.example.com/"))
        assertFalse(o.contains("https://todo.example.com:8443/"))
        assertFalse(o.contains("https://evil@todo.example.com/"))
        assertFalse(o.contains("https://todo.example.com.evil.example/"))
        assertNull(ServerOrigin.of("not a url \u0000"))
    }

    @Test
    fun startsAtTheMatrixOrTheAddSheet() {
        val o = ServerOrigin.parse("pi.local").getOrThrow()
        assertEquals("http://pi.local:8688/", o.start())
        assertEquals("http://pi.local:8688/#add=do", o.start(Launch(Quadrant.DO, "")))
        assertEquals("http://pi.local:8688/#add&title=Milk", o.start(Launch(null, "Milk")))
        assertEquals("pi.local:8688", o.label)
        assertEquals("todo.example.com", ServerOrigin.parse("https://todo.example.com").getOrThrow().label)
    }
}
