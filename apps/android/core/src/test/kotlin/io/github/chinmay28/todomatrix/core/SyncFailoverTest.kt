package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone mode's sync, failing over to the servers of "Connect to a server". */
class SyncFailoverTest {
    private val list = ServerList().add("a.local", "A").getOrThrow().add("b.local").getOrThrow().add("c.local").getOrThrow()

    @Test
    fun itsOwnServerFirstThenTheListsOthersInOrder() {
        val own = SyncSettings(true, "b.local")
        assertEquals(listOf("http://b.local:8688", "http://a.local:8688", "http://c.local:8688"), own.candidates(list).map { it.address })
        // Not in the list: still first, then all of the list.
        assertEquals(4, SyncSettings(true, "d.local").candidates(list).size)
        // In the list: named as the list names it.
        assertEquals("A", SyncSettings(true, "http://a.local:8688").candidates(list).first().label)
        // No list: its own server alone, which is how sync worked before.
        assertEquals(listOf("http://b.local:8688"), own.candidates(ServerList()).map { it.address })
        assertTrue(SyncSettings(true, "ftp://x").candidates(list).isEmpty())
    }

    @Test
    fun itStaysOnTheServerItMovedToWhileThatIsStillACandidate() {
        val s = SyncSettings(true, "a.local", using = "http://c.local:8688")
        assertEquals(2, s.current(s.candidates(list)))
        assertEquals(0, s.copy(using = "").current(s.candidates(list)))
        // Removed from the list since: back to its own.
        assertEquals(0, s.current(s.candidates(list.remove(2, keepOne = true).getOrThrow())))
    }

    @Test
    fun onlyNoAnswerOrAServerErrorCountsAsUnreachable() {
        assertEquals(ProbeOutcome.Healthy, SyncSettings.reachability(null, 200, ""))
        assertEquals(ProbeOutcome.Failed("timed out"), SyncSettings.reachability(SyncFailure.UNREACHABLE, 0, "timed out"))
        assertEquals(ProbeOutcome.Failed("HTTP 503"), SyncSettings.reachability(SyncFailure.FAILED, 503, ""))
        // It answered: a setting there to change, shown rather than routed around.
        assertEquals(ProbeOutcome.Healthy, SyncSettings.reachability(SyncFailure.UNSUPPORTED, 404, ""))
        assertEquals(ProbeOutcome.Healthy, SyncSettings.reachability(SyncFailure.REFUSED, 403, ""))
        assertEquals(ProbeOutcome.Healthy, SyncSettings.reachability(SyncFailure.FORMAT, 409, ""))
        assertEquals(ProbeOutcome.Healthy, SyncSettings.reachability(SyncFailure.FAILED, 400, ""))
    }
}
