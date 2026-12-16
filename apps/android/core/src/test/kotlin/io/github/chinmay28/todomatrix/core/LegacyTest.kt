package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyTest {
    private fun js(v: Any?) = Json.stringify(v)
    private val blob = """{"tasks":[{"id":"a","title":"old","quadrant":"later","createdAt":"2026-11-01T00:00:00.000Z","completedAt":null},"junk"]}"""

    @Test
    fun decodesWhatTheScriptAnswers() {
        assertEquals(Legacy.Found.Nothing, Legacy.decode(js(mapOf("none" to true))))
        val found = Legacy.decode(js(mapOf("raw" to blob))) as Legacy.Found.Tasks
        assertEquals(listOf("a"), found.tasks.map { it.id })
        // A blob the web app itself would read as empty is an empty store.
        assertEquals(Legacy.Found.Tasks(emptyList()), Legacy.decode(js(mapOf("raw" to "not json"))))
        assertEquals(Legacy.Found.Failed("SecurityError"), Legacy.decode(js(mapOf("error" to "SecurityError"))))
        assertTrue(Legacy.decode(null) is Legacy.Found.Failed)
        assertTrue(Legacy.decode("null") is Legacy.Found.Failed)
        assertTrue(Legacy.decode("{") is Legacy.Found.Failed)
    }

    @Test
    fun theScriptReadsTheWebAppsKey() {
        assertTrue(Legacy.READ.contains("'todo-matrix/v1'"))
        assertEquals("https://appassets.androidplatform.net", Legacy.ORIGIN)
    }

    @Test
    fun anEarlierVersionsTasksComeAcrossAndItsUserStaysOnThePhone() {
        val book = TaskBook(TaskBookTest.MemoryFile())
        val found = Legacy.decode(js(mapOf("raw" to blob)))
        val out = Legacy.apply(ModeState(), found, book)
        assertEquals(1, out.adopted)
        assertEquals(ModeState(AppMode.PHONE, legacyDone = true), out.state)
        assertEquals("old", book.state.tasks.single().title)
        // Once done, done; and a second run would not duplicate anything.
        assertEquals(0, Legacy.apply(out.state, found, book).adopted)
    }

    @Test
    fun aChosenModeIsLeftAlone() {
        val book = TaskBook(TaskBookTest.MemoryFile())
        val s = ModeState(AppMode.SERVER, ServerList.migrate("pi.local"))
        assertEquals(s.copy(legacyDone = true), Legacy.apply(s, Legacy.decode(js(mapOf("raw" to blob))), book).state)
    }

    @Test
    fun nothingThereIsDoneAndAFailureTriesAgain() {
        val book = TaskBook(TaskBookTest.MemoryFile())
        assertEquals(Legacy.Outcome(ModeState(legacyDone = true), 0), Legacy.apply(ModeState(), Legacy.Found.Nothing, book))
        assertEquals(Legacy.Outcome(ModeState(), 0), Legacy.apply(ModeState(), Legacy.Found.Failed("x"), book))
        // An empty old store does not decide the mode for the person.
        assertEquals(ModeState(legacyDone = true), Legacy.apply(ModeState(), Legacy.Found.Tasks(emptyList()), book).state)
    }
}
