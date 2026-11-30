package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TaskBookTest {
    class MemoryFile(var text: String? = null) : TaskFile {
        var writes = 0
        var quarantinedText: String? = null
        override fun read() = text
        override fun write(text: String) {
            writes++
            this.text = text
        }
        override fun quarantine() {
            quarantinedText = text
            text = null
        }
    }

    private val at = Instant.parse("2026-11-30T10:00:00Z")

    @Test
    fun theFileIsAlwaysABackupOfEveryTask() {
        val f = MemoryFile()
        val book = TaskBook(f) { at }
        book.add("Pay rent", Quadrant.DO)
        val id = book.state.tasks.single().id
        book.toggle(id)
        assertEquals(Backup.toBackup(book.state.tasks, at), f.text)
        val r = Backup.fromBackup(f.text!!) as Backup.Result.Ok
        assertEquals(book.state.tasks, r.tasks)
        assertEquals("2026-11-30T10:00:00.000Z", r.tasks[0].completedAt)
        // A fresh book reads it back.
        assertEquals(book.state, TaskBook(f).state)
    }

    @Test
    fun aChangeThatChangesNothingWritesNothing() {
        val f = MemoryFile()
        val book = TaskBook(f) { at }
        book.add("   ", Quadrant.DO)
        book.dispatch(Action.Remove("nope"))
        assertEquals(0, f.writes)
        assertNull(f.text)
    }

    @Test
    fun anUnreadableFileIsSetAsideNotOverwritten() {
        val f = MemoryFile("{ half a file")
        val book = TaskBook(f) { at }
        assertTrue(book.quarantined)
        assertEquals(State.EMPTY, book.state)
        assertEquals("{ half a file", f.quarantinedText)
    }

    @Test
    fun unreadableRowsAreCountedAndDropped() {
        val f = MemoryFile("""{"app":"todo-matrix","format":1,"tasks":[{"id":"a","title":"t","quadrant":"do","createdAt":"x","completedAt":null},{"id":2}]}""")
        val book = TaskBook(f)
        assertFalse(book.quarantined)
        assertEquals(1, book.loadSkipped)
        assertEquals(listOf("a"), book.state.tasks.map { it.id })
    }

    @Test
    fun importMergesAndNeverDeletes() {
        val book = TaskBook(MemoryFile()) { at }
        book.add("mine", Quadrant.DO)
        val mine = book.state.tasks.single()
        book.dispatch(Action.Import(listOf(mine.copy(title = "theirs"), Task("n", "new", Quadrant.LATER, "t", null))))
        assertEquals(listOf("theirs", "new"), book.state.tasks.map { it.title })
    }

    @Test
    fun adoptTakesOnlyWhatIsNotThereYet() {
        val book = TaskBook(MemoryFile()) { at }
        book.dispatch(Action.Add("a", "edited on the phone", Quadrant.DO, "t"))
        val old = listOf(Task("a", "old copy", Quadrant.LATER, "t", null), Task("b", "old", Quadrant.DO, "t", null))
        assertEquals(1, book.adopt(old))
        assertEquals(0, book.adopt(old))
        assertEquals(listOf("edited on the phone", "old"), book.state.tasks.map { it.title })
    }

    @Test
    fun listenersHearEachChange() {
        val book = TaskBook(MemoryFile()) { at }
        var heard = 0
        val stop = book.listen { heard++ }
        book.add("a", Quadrant.DO)
        stop()
        book.add("b", Quadrant.DO)
        assertEquals(1, heard)
    }

    @Test
    fun exportIsTheBackup() {
        val book = TaskBook(MemoryFile()) { at }
        book.add("a", Quadrant.SCHEDULE)
        assertEquals(Backup.toBackup(book.state.tasks, at), book.export(at))
    }
}
