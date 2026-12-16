package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FailoverJournalTest {
    private val a = ServerEntry(ServerOrigin("http", "a.local", 8688), "Home Pi")
    private val b = ServerEntry(ServerOrigin("https", "todo.example.com", 443))

    private fun event(at: Long, kind: FailoverKind = FailoverKind.FAILOVER, sync: Boolean = false) =
        FailoverEvent(at, kind, a, if (kind == FailoverKind.FAILOVER) b else null, Reasons.TIMED_OUT, sync)

    @Test
    fun newestFirstAndNoMoreThanTwenty() {
        var j = FailoverJournal()
        for (i in 1..21) j = j.add(event(i.toLong()))
        assertEquals(20, FailoverJournal.CAPACITY)
        assertEquals(20, j.events.size)
        assertEquals(21L, j.events.first().at)
        // The 21st dropped the oldest.
        assertEquals(2L, j.events.last().at)
    }

    @Test
    fun itIsStoredAsJsonAndReadBack() {
        val j = FailoverJournal().add(event(1_700_000_000_000)).add(event(1_700_000_100_000, FailoverKind.NONE_REACHABLE)).add(event(1_700_000_200_000, sync = true))
        val text = j.encode()
        assertTrue(text.startsWith("""[{"at":1700000200000,"kind":"failover","from":{"address":"http://a.local:8688","name":"Home Pi"},"to":{"address":"https://todo.example.com","name":""},"reason":"timed out","via":"sync"}"""))
        assertTrue(text.contains("""{"at":1700000100000,"kind":"none-reachable","from":{"address":"http://a.local:8688","name":"Home Pi"},"reason":"timed out"}"""))
        assertEquals(j, FailoverJournal.parse(text))
        assertEquals(FailoverJournal(), FailoverJournal.parse(FailoverJournal().encode()))
    }

    @Test
    fun aCorruptJournalIsDroppedNeverThrown() {
        for (garbage in listOf(null, "", "{", "not json", "{}", "42", "\"x\"", "[1,2", "\u0000")) {
            assertEquals(garbage.toString(), FailoverJournal(), FailoverJournal.parse(garbage))
        }
    }

    @Test
    fun eventsThatDoNotReadAreLeftOut() {
        val good = """{"at":5,"kind":"failover","from":{"address":"a.local"},"to":{"address":"b.local"},"reason":"HTTP 503"}"""
        val text = "[" + listOf(
            good,
            "7",
            """{"at":-1,"kind":"failover","from":{"address":"a.local"},"to":{"address":"b.local"},"reason":"x"}""",
            """{"at":6,"kind":"sideways","from":{"address":"a.local"},"reason":"x"}""",
            """{"at":6,"kind":"failover","from":{"address":"a.local"},"reason":"x"}""",
            """{"at":6,"kind":"failover","from":{"address":"ftp://a"},"to":{"address":"b.local"},"reason":"x"}""",
            """{"at":6,"kind":"none-reachable","from":{"address":"a.local"}}""",
            """{"at":3,"kind":"none-reachable","from":{"address":"a.local"},"reason":"timed out"}""",
        ).joinToString(",") + "]"
        val j = FailoverJournal.parse(text)
        assertEquals(listOf(5L, 3L), j.events.map { it.at })
        assertEquals("b.local:8688", j.events[0].to?.label)
        assertEquals("HTTP 503", j.events[0].reason)
    }

    @Test
    fun aLongStoredJournalIsCutToTwentyNewestFirst() {
        val text = "[" + (1..30).joinToString(",") { """{"at":$it,"kind":"none-reachable","from":{"address":"a.local"},"reason":"x"}""" } + "]"
        val j = FailoverJournal.parse(text)
        assertEquals(20, j.events.size)
        assertEquals(30L, j.events.first().at)
    }

    @Test
    fun theWordsOfTheNoticeAndTheJournal() {
        assertEquals("Couldn't reach Home Pi — switched to todo.example.com", event(1).notice)
        assertEquals("Couldn't reach Home Pi or any other server in the list", event(1, FailoverKind.NONE_REACHABLE).notice)
        assertEquals("Sync couldn't reach Home Pi — switched to todo.example.com", event(1, sync = true).notice)
        assertEquals("Home Pi (a.local:8688) → todo.example.com. Why: timed out.", event(1).detail)
        assertEquals("Home Pi (a.local:8688) → none reachable. Why: timed out.", event(1, FailoverKind.NONE_REACHABLE).detail)
        assertEquals("Sync: Home Pi (a.local:8688) → todo.example.com. Why: timed out.", event(1, sync = true).detail)
    }
}
