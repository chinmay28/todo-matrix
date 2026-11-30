package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** src/store.test.ts, case for case: the reducer and its queries answer as the web app's do. */
class StoreTest {
    private val t0 = "2026-08-23T10:00:00.000Z"
    private val t1 = "2026-08-23T11:00:00.000Z"

    private fun withTasks(vararg adds: Triple<String, String, Quadrant>): State =
        adds.fold(State.EMPTY) { s, (id, title, q) -> Store.reduce(s, Action.Add(id, title, q, t0)) }

    private fun add(id: String, title: String = id, q: Quadrant = Quadrant.DO) = Triple(id, title, q)

    private fun task(id: String, q: Quadrant, title: String = id) = Task(id, title, q, t0, null)

    // describe('reduce')

    @Test
    fun addsATrimmedTaskAndIgnoresBlankTitles() {
        val s = Store.reduce(State.EMPTY, Action.Add("a", "  pay rent  ", Quadrant.DO, t0))
        assertEquals(listOf(Task("a", "pay rent", Quadrant.DO, t0, null)), s.tasks)
        assertEquals(emptyList<Task>(), Store.reduce(State.EMPTY, Action.Add("b", "   ", Quadrant.DO, t0)).tasks)
    }

    @Test
    fun togglesCompletionBothWays() {
        var s = withTasks(add("a", "x"))
        s = Store.reduce(s, Action.Toggle("a", t1))
        assertEquals(t1, s.tasks[0].completedAt)
        s = Store.reduce(s, Action.Toggle("a", t1))
        assertNull(s.tasks[0].completedAt)
    }

    @Test
    fun movesATaskBetweenQuadrants() {
        var s = withTasks(add("a", "x", Quadrant.DO))
        s = Store.reduce(s, Action.Move("a", Quadrant.LATER))
        assertEquals(emptyList<Task>(), Store.openTasks(s, Quadrant.DO))
        assertEquals(listOf("a"), Store.openTasks(s, Quadrant.LATER).map { it.id })
    }

    @Test
    fun renamesWithTrimmingAndRefusesAnEmptyRename() {
        var s = withTasks(add("a", "x"))
        s = Store.reduce(s, Action.Rename("a", "  y  "))
        assertEquals("y", s.tasks[0].title)
        s = Store.reduce(s, Action.Rename("a", " "))
        assertEquals("y", s.tasks[0].title)
    }

    @Test
    fun removesATaskAndClearsOnlyOneQuadrantOfDoneTasks() {
        var s = withTasks(add("a", "a", Quadrant.DO), add("b", "b", Quadrant.DO), add("c", "c", Quadrant.LATER))
        s = Store.reduce(s, Action.Remove("a"))
        assertEquals(listOf("b", "c"), s.tasks.map { it.id })
        s = Store.reduce(s, Action.Toggle("b", t1))
        s = Store.reduce(s, Action.Toggle("c", t1))
        s = Store.reduce(s, Action.ClearDone(Quadrant.DO))
        assertEquals(listOf("c"), s.tasks.map { it.id })
        assertEquals(listOf("c"), Store.doneTasks(s, Quadrant.LATER).map { it.id })
    }

    // describe('quadrantFor')

    @Test
    fun mapsTheImportanceUrgencyAnswersOntoTheFourQuadrants() {
        assertEquals(Quadrant.DO, Quadrant.forAnswers(important = true, urgent = true))
        assertEquals(Quadrant.SCHEDULE, Quadrant.forAnswers(important = true, urgent = false))
        assertEquals(Quadrant.DELEGATE, Quadrant.forAnswers(important = false, urgent = true))
        assertEquals(Quadrant.LATER, Quadrant.forAnswers(important = false, urgent = false))
    }

    // describe('persistence') — the localStorage blob, which the phone app reads to migrate.

    @Test
    fun roundTripsStateThroughStorage() {
        val s = withTasks(add("a", "x", Quadrant.SCHEDULE))
        assertEquals(s, Store.loadBlob(Store.saveBlob(s)))
    }

    @Test
    fun returnsAnEmptyStateForMissingCorruptOrForeignValues() {
        assertEquals(State.EMPTY, Store.loadBlob(null))
        assertEquals(State.EMPTY, Store.loadBlob("not json"))
        assertEquals(State.EMPTY, Store.loadBlob("""{"tasks": 42}"""))
    }

    @Test
    fun dropsInvalidTasksButKeepsValidOnes() {
        val raw = """{"tasks":[{"id":"a","title":"ok","quadrant":"do","createdAt":"$t0","completedAt":null},""" +
            """{"id":"b","title":"bad quadrant","quadrant":"nope","createdAt":"$t0","completedAt":null},"garbage"]}"""
        assertEquals(listOf("a"), Store.loadBlob(raw).tasks.map { it.id })
    }

    // describe('import and counts')

    @Test
    fun mergesByIdTheBackupWinsForATaskBothHoldNewTasksFollow() {
        val s0 = State(listOf(task("a", Quadrant.DO), task("b", Quadrant.LATER)))
        val s1 = Store.reduce(s0, Action.Import(listOf(task("b", Quadrant.SCHEDULE, "b, moved"), task("c", Quadrant.DELEGATE))))
        assertEquals(
            listOf(Triple("a", Quadrant.DO, "a"), Triple("b", Quadrant.SCHEDULE, "b, moved"), Triple("c", Quadrant.DELEGATE, "c")),
            s1.tasks.map { Triple(it.id, it.quadrant, it.title) },
        )
    }

    @Test
    fun neverRemovesATaskTheDeviceAlreadyHas() {
        val s0 = State(listOf(task("a", Quadrant.DO)))
        assertEquals(s0, Store.reduce(s0, Action.Import(emptyList())))
    }

    @Test
    fun countsOpenTasksPerQuadrantEveryQuadrantPresent() {
        var s = State(listOf(task("a", Quadrant.DO), task("b", Quadrant.DO), task("c", Quadrant.LATER)))
        s = Store.reduce(s, Action.Toggle("b", t1))
        val c = Store.openCounts(s)
        assertEquals(listOf(1, 0, 0, 1), Quadrant.entries.map { c[it] })
        assertEquals(listOf(0, 0, 0, 0), Quadrant.entries.map { Store.openCounts(State.EMPTY)[it] })
    }

    // Beyond the web suite: what the screens rely on.

    @Test
    fun completedTasksAreMostRecentlyFinishedFirst() {
        var s = withTasks(add("a"), add("b"), add("c"))
        s = Store.reduce(s, Action.Toggle("a", "2026-08-23T12:00:00.000Z"))
        s = Store.reduce(s, Action.Toggle("c", "2026-08-23T13:00:00.000Z"))
        s = Store.reduce(s, Action.Toggle("b", "2026-08-23T11:30:00.000Z"))
        assertEquals(listOf("c", "a", "b"), Store.doneTasks(s, Quadrant.DO).map { it.id })
        assertEquals(emptyList<Task>(), Store.openTasks(s, Quadrant.DO))
    }

    @Test
    fun unknownIdsChangeNothing() {
        val s = withTasks(add("a"))
        for (a in listOf(Action.Toggle("z", t1), Action.Move("z", Quadrant.LATER), Action.Rename("z", "q"), Action.Remove("z"))) {
            assertEquals(s, Store.reduce(s, a))
        }
    }

    @Test
    fun anImportNamingAnIdTwiceKeepsTheLaterRowAtTheFirstPlace() {
        val s = Store.reduce(State.EMPTY, Action.Import(listOf(task("x", Quadrant.DO, "one"), task("y", Quadrant.DO), task("x", Quadrant.LATER, "two"))))
        assertEquals(listOf("x" to "two", "y" to "y"), s.tasks.map { it.id to it.title })
    }

    @Test
    fun trimIsJavaScriptsTrim() {
        assertEquals("a", Store.reduce(State.EMPTY, Action.Add("a", "\u00A0\uFEFF a \u2003\n", Quadrant.DO, t0)).tasks[0].title)
    }
}
