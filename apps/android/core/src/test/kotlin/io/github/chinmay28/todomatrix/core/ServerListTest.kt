package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerListTest {
    private fun list(vararg addresses: String): ServerList =
        addresses.fold(ServerList()) { l, a -> l.add(a).getOrThrow() }

    private fun ServerList.labels() = entries.map { it.label }

    @Test
    fun addressesAreReadAsTheFirstScreenReadsThem() {
        val l = list("pi.local", "https://todo.example.com/path?q=1", "HTTP://NAS.local:9000")
        assertEquals(listOf("http://pi.local:8688", "https://todo.example.com", "http://nas.local:9000"), l.entries.map { it.address })
        assertEquals("Enter the server's address.", ServerList().add("  ").exceptionOrNull()?.message)
        assertEquals("The address must start with http:// or https://.", ServerList().add("ftp://x").exceptionOrNull()?.message)
    }

    @Test
    fun theFirstServerAddedIsTheOneInUse() {
        val l = list("pi.local", "nas.local")
        assertEquals(0, l.activeIndex)
        assertEquals("pi.local:8688", l.active?.label)
        assertNull(ServerList().active)
    }

    @Test
    fun aRepeatIsRefusedHoweverItIsTyped() {
        val l = list("pi.local")
        assertEquals(ServerList.DUPLICATE, l.add("http://pi.local:8688/").exceptionOrNull()?.message)
        assertEquals(ServerList.DUPLICATE, l.add("PI.LOCAL:8688", "Other name").exceptionOrNull()?.message)
        // A different port is a different server.
        assertEquals(2, l.add("pi.local:9000").getOrThrow().size)
    }

    @Test
    fun namesAreOptionalAndShownInsteadOfTheAddress() {
        val l = ServerList().add("pi.local", "  Home Pi ").getOrThrow().add("nas.local").getOrThrow()
        assertEquals(listOf("Home Pi", "nas.local:8688"), l.labels())
        assertEquals("Home Pi (pi.local:8688)", l.entries[0].description)
        assertEquals("nas.local:8688", l.entries[1].description)
    }

    @Test
    fun editingChangesOneEntryInPlaceAndRefusesAnotherOnesAddress() {
        val l = list("a.local", "b.local")
        val e = l.edit(1, "c.local:1234", "C").getOrThrow()
        assertEquals(listOf("a.local:8688", "C"), e.labels())
        assertEquals("http://c.local:1234", e.entries[1].address)
        // Its own address, renamed: fine.
        assertEquals("B", l.edit(1, "b.local", "B").getOrThrow().entries[1].label)
        assertEquals(ServerList.DUPLICATE, l.edit(1, "a.local", "").exceptionOrNull()?.message)
        assertTrue(l.edit(5, "x.local", "").isFailure)
        assertTrue(l.edit(0, "", "").isFailure)
    }

    @Test
    fun removingKeepsTheRightServerInUse() {
        val l = list("a.local", "b.local", "c.local").use(1)
        // Before the one in use: it moves up with the rest.
        assertEquals("b.local:8688", l.remove(0, keepOne = true).getOrThrow().active?.label)
        // After it: unchanged.
        assertEquals("b.local:8688", l.remove(2, keepOne = true).getOrThrow().active?.label)
        // The one in use: the next takes its place, or the one before at the end.
        assertEquals("c.local:8688", l.remove(1, keepOne = true).getOrThrow().active?.label)
        assertEquals("b.local:8688", l.use(2).remove(2, keepOne = true).getOrThrow().active?.label)
    }

    @Test
    fun theLastServerCanOnlyGoWhenNotInUse() {
        val l = list("a.local")
        assertEquals(ServerList.LAST, l.remove(0, keepOne = true).exceptionOrNull()?.message)
        val empty = l.remove(0, keepOne = false).getOrThrow()
        assertTrue(empty.isEmpty())
        assertEquals(0, empty.activeIndex)
        assertTrue(l.remove(3, keepOne = false).isFailure)
    }

    @Test
    fun movingReordersAndTheServerInUseStaysInUse() {
        val l = list("a.local", "b.local", "c.local").use(0)
        val down = l.move(0, +1)
        assertEquals(listOf("b.local:8688", "a.local:8688", "c.local:8688"), down.labels())
        assertEquals("a.local:8688", down.active?.label)
        // Moving another past it shifts its index, not which one it is.
        val up = l.move(2, -1).move(1, -1)
        assertEquals(listOf("c.local:8688", "a.local:8688", "b.local:8688"), up.labels())
        assertEquals("a.local:8688", up.active?.label)
        val b = l.use(1).move(0, +1)
        assertEquals("b.local:8688", b.active?.label)
        assertEquals(0, b.activeIndex)
        // Past either end: nothing.
        assertEquals(l, l.move(0, -1))
        assertEquals(l, l.move(2, +1))
    }

    @Test
    fun connectUsesAListedServerOrAddsOne() {
        val l = list("a.local", "b.local")
        assertEquals(l.use(1), l.connect("http://b.local:8688").getOrThrow())
        val added = l.connect("c.local").getOrThrow()
        assertEquals(3, added.size)
        assertEquals("c.local:8688", added.active?.label)
        assertTrue(l.connect("ftp://c").isFailure)
    }

    @Test
    fun theOneAddressOfAnEarlierVersionBecomesTheOnlyEntry() {
        assertEquals(ServerList(listOf(ServerEntry(ServerOrigin("http", "pi.local", 8688)))), ServerList.migrate("http://pi.local:8688"))
        assertEquals(ServerList(), ServerList.migrate(""))
        assertEquals(ServerList(), ServerList.migrate("ftp://what"))
    }

    @Test
    fun itIsStoredAsJsonAndReadBack() {
        val l = ServerList().add("pi.local", "Home \"Pi\"").getOrThrow().add("https://todo.example.com").getOrThrow().use(1)
        val text = l.encode()
        assertEquals(
            """{"active":1,"servers":[{"address":"http://pi.local:8688","name":"Home \"Pi\""},{"address":"https://todo.example.com","name":""}]}""",
            text,
        )
        assertEquals(l, ServerList.decode(text))
        assertEquals(ServerList(), ServerList.decode(ServerList().encode()))
    }

    @Test
    fun aStoredListThatDoesNotReadIsNull() {
        assertNull(ServerList.decode(null))
        assertNull(ServerList.decode(""))
        assertNull(ServerList.decode("{"))
        assertNull(ServerList.decode("[]"))
        assertNull(ServerList.decode("""{"servers":7}"""))
    }

    @Test
    fun badEntriesInAStoredListAreLeftOutAndTheActiveOneFollows() {
        val l = ServerList.decode(
            """{"active":3,"servers":[{"address":"ftp://x"},{"address":"a.local"},"junk",{"address":"b.local","name":5},{"address":"a.local"}]}""",
        )!!
        assertEquals(listOf("a.local:8688", "b.local:8688"), l.labels())
        assertEquals(1, l.activeIndex)
        assertEquals(0, ServerList.decode("""{"active":9,"servers":[{"address":"a.local"}]}""")!!.activeIndex)
        assertEquals(0, ServerList.decode("""{"servers":[{"address":"a.local"}]}""")!!.activeIndex)
    }
}
