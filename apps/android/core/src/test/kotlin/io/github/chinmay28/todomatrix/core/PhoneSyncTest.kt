package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The phone as a syncing instance, against a server that folds as scripts/serve.mjs does (the same merge). */
class PhoneSyncTest {
    private val at = Instant.parse("2026-12-01T09:00:00Z")

    /** scripts/serve.mjs's exchange: fold the caller's replica in, answer with the server's. */
    private class Server {
        var replica = Replica.empty("server-test")

        fun exchange(body: String): String {
            val theirs = (Sync.decode(Json.parse(body)) as Sync.Decoded.Ok).replica
            replica = Sync.merge(replica, theirs).replica
            return Json.stringify(Sync.encode(replica))
        }
    }

    private class Phone(name: String, val at: Instant, tasksText: String? = null, syncText: String? = null) {
        val tasksFile = TaskBookTest.MemoryFile(tasksText)
        val syncFile = TaskBookTest.MemoryFile(syncText)
        // A clock that moves: tasks made one after another are in that order everywhere.
        private var ticks = 0L
        val book = TaskBook(tasksFile) { at.plusSeconds(ticks++) }
        val sync = PhoneSync(book, syncFile) { name }

        init {
            book.listen { sync.noteChange() }
        }

        fun exchange(server: Server): SyncFailure? = sync.incoming(server.exchange(sync.outgoing()))

        val titles get() = book.state.tasks.map { it.title }
    }

    private fun rename(p: Phone, from: String, to: String) =
        p.book.dispatch(Action.Rename(p.book.state.tasks.first { it.title == from }.id, to))

    @Test
    fun nothingIsKeptUntilSyncIsFirstUsed() {
        val a = Phone("a", at)
        a.book.add("Pay rent", Quadrant.DO)
        assertFalse(a.sync.begun)
        assertFalse(a.sync.noteChange())
        assertNull(a.syncFile.text)
        assertEquals(emptyList<Conflict>(), a.sync.conflicts)
    }

    @Test
    fun theFirstExchangeIsAMergeAndTheTasksFileStaysABackup() {
        val server = Server()
        val a = Phone("a", at)
        val b = Phone("b", at)
        a.book.add("From a", Quadrant.DO)
        b.book.dispatch(Action.Add("b1", "From b", Quadrant.LATER, "2026-12-02T09:00:00.000Z"))
        assertNull(a.exchange(server))
        assertNull(b.exchange(server))
        assertNull(a.exchange(server))
        assertEquals(listOf("From a", "From b"), a.titles)
        assertEquals(a.book.state, b.book.state)
        // tasks.json is still exactly a backup of the tasks: no versions, no instance, no deletions.
        assertEquals(Backup.Result.Ok(a.book.state.tasks, 0), Backup.fromBackup(a.tasksFile.text!!))
        val exportedAt = Instant.parse((Json.parse(a.tasksFile.text!!) as Map<*, *>)["exportedAt"] as String)
        assertEquals(Backup.toBackup(a.book.state.tasks, exportedAt), a.tasksFile.text)
        assertEquals(listOf("app", "format", "exportedAt", "tasks"), (Json.parse(a.tasksFile.text!!) as Map<*, *>).keys.toList())
        // And the replica is a file of its own.
        assertEquals("a", (Json.parse(a.syncFile.text!!) as Map<*, *>)["instance"])
    }

    @Test
    fun everyWayOfChangingTheTasksIsCounted() {
        val server = Server()
        val a = Phone("a", at)
        val b = Phone("b", at)
        fun both() {
            a.exchange(server)
            b.exchange(server)
            assertEquals(a.book.state, b.book.state)
        }
        a.book.add("x", Quadrant.DO)
        a.book.add("y", Quadrant.DO)
        both()
        val x = a.book.state.tasks[0].id
        val y = a.book.state.tasks[1].id
        a.book.dispatch(Action.Rename(x, "Renamed"))
        both()
        a.book.dispatch(Action.Move(x, Quadrant.LATER))
        both()
        a.book.toggle(y)
        both()
        a.book.dispatch(Action.ClearDone(Quadrant.DO))
        both()
        assertEquals(listOf("Renamed"), b.titles)
        a.book.dispatch(Action.Import(listOf(a.book.state.tasks[0].copy(title = "From a backup"), Task("z", "z", Quadrant.DO, "2026-12-03T09:00:00.000Z", null))))
        both()
        assertEquals(listOf("From a backup", "z"), b.titles)
        a.book.dispatch(Action.Remove("z"))
        both()
        assertEquals(listOf("From a backup"), b.titles)
        // Brought in here after newer tasks, it stays where this phone put it;
        // arriving on the other, it goes in by its creation time.
        assertEquals(1, a.book.adopt(listOf(Task("old", "From the old version", Quadrant.DO, "2026-11-01T09:00:00.000Z", null))))
        a.exchange(server)
        b.exchange(server)
        assertEquals(listOf("From a backup", "From the old version"), a.titles)
        assertEquals(listOf("From the old version", "From a backup"), b.titles)
        assertEquals(a.book.state.tasks.toSet(), b.book.state.tasks.toSet())
    }

    @Test
    fun aTaskChangedOnBothWhileApartIsKeptBothWaysUntilEitherPicks() {
        val server = Server()
        val a = Phone("a", at)
        val b = Phone("b", at)
        a.book.add("Pay rent", Quadrant.DO)
        a.book.add("Buy milk", Quadrant.DO)
        a.exchange(server)
        b.exchange(server)
        // Apart: each changes the rent task, and b a task a leaves alone.
        rename(a, "Pay rent", "Pay rent (a)")
        rename(b, "Pay rent", "Pay rent (b)")
        rename(b, "Buy milk", "Buy oat milk")
        a.exchange(server)
        b.exchange(server)
        assertEquals(listOf("Pay rent (b)", "Buy oat milk"), b.titles)
        assertEquals(listOf(listOf("Pay rent (b)", "Pay rent (a)")), b.sync.conflicts.map { c -> c.versions.map { it?.title } })
        a.exchange(server)
        assertEquals(listOf("Pay rent (a)", "Buy oat milk"), a.titles)
        assertEquals(listOf(listOf("Pay rent (a)", "Pay rent (b)")), a.sync.conflicts.map { c -> c.versions.map { it?.title } })

        // An edit while it waits shows in the question at once.
        a.book.dispatch(Action.Move(a.book.state.tasks[0].id, Quadrant.LATER))
        assertEquals(Quadrant.LATER, a.sync.conflicts.single().versions[0]?.quadrant)

        // a keeps b's; the pick travels as a change and settles it on b.
        a.sync.keep(a.book.state.tasks[0].id, b.book.state.tasks[0])
        assertEquals(listOf("Pay rent (b)", "Buy oat milk"), a.titles)
        assertEquals(emptyList<Conflict>(), a.sync.conflicts)
        a.exchange(server)
        b.exchange(server)
        assertEquals(emptyList<Conflict>(), b.sync.conflicts)
        assertEquals(a.book.state, b.book.state)
        assertEquals(a.syncFile.text!!.substringAfter("\"records\""), b.syncFile.text!!.substringAfter("\"records\""))
    }

    @Test
    fun deletedOnOneAndChangedOnTheOtherIsAskedAbout() {
        val server = Server()
        val a = Phone("a", at)
        val b = Phone("b", at)
        a.book.add("Call the bank", Quadrant.DO)
        a.exchange(server)
        b.exchange(server)
        a.book.dispatch(Action.Remove(a.book.state.tasks[0].id))
        rename(b, "Call the bank", "Call the bank today")
        a.exchange(server)
        b.exchange(server)
        a.exchange(server)
        assertEquals(emptyList<String>(), a.titles)
        assertEquals(listOf(null, "Call the bank today"), a.sync.conflicts.single().versions.map { it?.title })
        assertEquals("Call the bank today", a.sync.conflicts.single().title)
        // Keeping the task brings it back here.
        a.sync.keep(a.sync.conflicts.single().id, a.sync.conflicts.single().versions[1])
        assertEquals(listOf("Call the bank today"), a.titles)
        a.exchange(server)
        b.exchange(server)
        assertEquals(emptyList<Conflict>(), b.sync.conflicts)
        assertEquals(listOf("Call the bank today"), b.titles)
    }

    @Test
    fun anEditMadeWhileARequestIsOutIsNotWrittenOver() {
        val server = Server()
        val a = Phone("a", at)
        val b = Phone("b", at)
        a.book.add("Original", Quadrant.DO)
        a.exchange(server)
        b.exchange(server)
        rename(b, "Original", "From b")
        b.exchange(server)
        // a's request goes out, and before the answer is folded in a renames the task.
        val answer = server.exchange(a.sync.outgoing())
        rename(a, "Original", "From a, meanwhile")
        assertNull(a.sync.incoming(answer))
        assertEquals(listOf("From a, meanwhile"), a.titles)
        assertEquals(listOf(listOf("From a, meanwhile", "From b")), a.sync.conflicts.map { c -> c.versions.map { it?.title } })
    }

    @Test
    fun theTasksAreWrittenBeforeTheReplica() {
        val server = Server()
        val a = Phone("a", at)
        val b = Phone("b", at)
        a.book.add("Original", Quadrant.DO)
        a.exchange(server)
        b.exchange(server)
        rename(b, "Original", "From b")
        b.exchange(server)
        val answer = server.exchange(a.sync.outgoing())
        // The process dies after tasks.json is written and before sync.json is.
        val replicaBefore = a.syncFile.text
        a.sync.incoming(answer)
        val reopened = Phone("a", at, tasksText = a.tasksFile.text, syncText = replicaBefore)
        assertEquals(listOf("From b"), reopened.titles)
        assertNull(reopened.exchange(server))
        // Read as a change of its own that says what the server says: joined, not asked about.
        assertEquals(emptyList<Conflict>(), reopened.sync.conflicts)
        assertEquals(listOf("From b"), reopened.titles)
        b.exchange(server)
        assertEquals(emptyList<Conflict>(), b.sync.conflicts)
    }

    @Test
    fun whatArrivesIsNotCountedAsThisPhonesChange() {
        val server = Server()
        val a = Phone("a", at)
        val b = Phone("b", at)
        a.book.add("x", Quadrant.DO)
        a.exchange(server)
        val writes = b.syncFile.writes
        b.exchange(server)
        // Once for what was sent, once for what came back — the book's listener added none.
        assertEquals(writes + 2, b.syncFile.writes)
        assertFalse(b.sync.noteChange())
        // And an exchange that brings nothing writes nothing.
        b.exchange(server)
        assertEquals(writes + 2, b.syncFile.writes)
    }

    @Test
    fun aReopenedAppCarriesOnAsTheSameInstance() {
        val server = Server()
        val a = Phone("a", at)
        a.book.add("x", Quadrant.DO)
        a.exchange(server)
        val reopened = Phone("someone-else", at, a.tasksFile.text, a.syncFile.text)
        assertTrue(reopened.sync.begun)
        assertTrue(reopened.sync.outgoing().contains("\"instance\":\"a\""))
        // Changes made with the app closed to sync (there are none on a phone, but a restore could) are still counted.
        rename(reopened, "x", "x, later")
        assertNull(reopened.exchange(server))
        assertEquals(mapOf("a" to 2L), server.replica.records.single().versions.single().vv)
    }

    @Test
    fun anAnswerThatIsNotAReplicaChangesNothingAndSaysWhy() {
        val a = Phone("a", at)
        a.book.add("x", Quadrant.DO)
        a.sync.outgoing()
        val before = a.syncFile.text
        assertEquals(SyncFailure.UNSUPPORTED, a.sync.incoming("<!doctype html>"))
        assertEquals(SyncFailure.UNSUPPORTED, a.sync.incoming("""{"tasks":[]}"""))
        assertEquals(SyncFailure.FORMAT, a.sync.incoming("""{"format":2,"instance":"s","records":[]}"""))
        assertEquals(before, a.syncFile.text)
        assertEquals(listOf("x"), a.titles)
    }

    @Test
    fun anUnreadableReplicaIsSetAsideAndTheNextExchangeIsAMerge() {
        val server = Server()
        val a = Phone("a", at)
        a.book.add("x", Quadrant.DO)
        a.exchange(server)
        val damaged = Phone("a2", at, a.tasksFile.text, "{ half a file")
        assertTrue(damaged.sync.quarantined)
        assertEquals("{ half a file", damaged.syncFile.quarantinedText)
        assertNull(damaged.exchange(server))
        // Same task, same content: nothing to ask, nothing lost.
        assertEquals(listOf("x"), damaged.titles)
        assertEquals(emptyList<Conflict>(), damaged.sync.conflicts)
    }

    @Test
    fun httpStatusesMeanWhatTheWebClientTakesThemToMean() {
        assertEquals(SyncFailure.FORMAT, PhoneSync.failure(409))
        assertEquals(SyncFailure.REFUSED, PhoneSync.failure(403))
        assertEquals(SyncFailure.UNSUPPORTED, PhoneSync.failure(404))
        assertEquals(SyncFailure.UNSUPPORTED, PhoneSync.failure(405))
        assertEquals(SyncFailure.FAILED, PhoneSync.failure(500))
        assertEquals(SyncFailure.FAILED, PhoneSync.failure(413))
    }

    @Test
    fun settingsAreOffUntilTurnedOnAndReadAnAddressAsTheFirstScreenDoes() {
        assertEquals(SyncSettings(false, ""), SyncSettings())
        assertNull(SyncSettings().label)
        assertNull(SyncSettings(enabled = false, address = "pi.local").label)
        val on = SyncSettings(enabled = true, address = "pi.local")
        assertEquals("http://pi.local:8688", on.server.toString())
        assertEquals("pi.local:8688", on.label)
        assertEquals("http://pi.local:8688/api/sync/exchange", "${on.server}${PhoneSync.EXCHANGE_PATH}")
        assertNull(SyncSettings(true, "   ").server)
        assertEquals("https://todo.example.com", SyncSettings(true, "https://todo.example.com/app").server.toString())
    }
}
