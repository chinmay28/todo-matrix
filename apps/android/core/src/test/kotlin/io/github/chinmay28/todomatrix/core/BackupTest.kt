package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** src/backup.test.ts, case for case, plus the golden files the web suite also checks. */
class BackupTest {
    private fun task(id: String, q: Quadrant = Quadrant.DO, completedAt: String? = null) =
        Task(id, "Task $id", q, "2026-11-16T09:00:00.000Z", completedAt)

    private fun resource(name: String) = javaClass.getResource("/$name")!!.readText()

    @Test
    fun roundTripsEveryTaskCompletedOnesIncluded() {
        val tasks = listOf(task("a"), task("b", Quadrant.LATER, "2026-11-16T10:00:00.000Z"))
        val text = Backup.toBackup(tasks, Instant.parse("2026-11-16T12:00:00Z"))
        assertEquals(Backup.Result.Ok(tasks, 0), Backup.fromBackup(text))
    }

    @Test
    fun namesTheAppTheFormatAndWhenItWasMade() {
        val o = Json.parse(Backup.toBackup(emptyList(), Instant.parse("2026-11-16T12:00:00Z"))) as Map<*, *>
        assertEquals("todo-matrix", o["app"])
        assertEquals(Backup.FORMAT.toDouble(), o["format"])
        assertEquals("2026-11-16T12:00:00.000Z", o["exportedAt"])
        assertEquals(emptyList<Any>(), o["tasks"])
    }

    @Test
    fun acceptsTheBareLocalStorageBlob() {
        assertEquals(Backup.Result.Ok(listOf(task("a")), 0), Backup.fromBackup(Store.saveBlob(State(listOf(task("a"))))))
    }

    @Test
    fun skipsAndCountsMalformedRowsRatherThanFailingTheFile() {
        val a = Json.stringify(task("a").toJson())
        val bad = Json.stringify(task("b").toJson() + ("quadrant" to "nope"))
        val text = """{"app":"todo-matrix","format":1,"tasks":[$a,{"id":1},null,$bad]}"""
        assertEquals(Backup.Result.Ok(listOf(task("a")), 3), Backup.fromBackup(text))
    }

    @Test
    fun refusesWhatIsNotABackupSayingWhy() {
        for (text in listOf("not json", "[]", "null", "42", """{"tasks": "x"}""", "{}")) {
            assertTrue(text, Backup.fromBackup(text) is Backup.Result.Error)
        }
        assertEquals("That file is not a To Do Matrix backup (not JSON).", (Backup.fromBackup("not json") as Backup.Result.Error).error)
        assertTrue((Backup.fromBackup("""{"app":"other","tasks":[]}""") as Backup.Result.Error).error.contains("another app"))
        assertTrue((Backup.fromBackup("""{"app":"todo-matrix","format":${Backup.FORMAT + 1},"tasks":[]}""") as Backup.Result.Error).error.contains("newer version"))
    }

    @Test
    fun namesTheFileAfterTheLocalDay() {
        assertEquals("todo-matrix-2026-01-05.json", Backup.fileName(LocalDate.of(2026, 1, 5)))
    }

    // The contract with the web app: these files were written by its
    // toBackup() (JSON.stringify), and src/backup.test.ts checks them too.

    @Test
    fun writesTheWebAppsBytesExactly() {
        for (name in listOf("backup-golden.json", "backup-empty.json")) {
            val golden = resource(name)
            val r = Backup.fromBackup(golden) as Backup.Result.Ok
            assertEquals(0, r.skipped)
            val at = Instant.parse((Json.parse(golden) as Map<*, *>)["exportedAt"] as String)
            assertEquals(name, golden, Backup.toBackup(r.tasks, at))
        }
    }

    @Test
    fun theGoldenFileReadsAsItsTasks() {
        val r = Backup.fromBackup(resource("backup-golden.json")) as Backup.Result.Ok
        assertEquals(listOf(Quadrant.DO, Quadrant.SCHEDULE, Quadrant.DELEGATE, Quadrant.LATER), r.tasks.map { it.quadrant })
        assertEquals("Say \"hi\" \\ to Zoë — 日本 🎉", r.tasks[1].title)
        assertEquals("2026-11-17T08:00:00.123Z", r.tasks[1].completedAt)
    }

    @Test
    fun messagesAreTheWebMenus() {
        assertEquals("Imported 1 task.", Backup.importedMessage(Backup.Result.Ok(listOf(task("a")), 0)))
        assertEquals("Imported 0 tasks (2 unreadable, skipped).", Backup.importedMessage(Backup.Result.Ok(emptyList(), 2)))
        assertEquals("Exported 3 tasks.", Backup.exportedMessage(3))
    }

    @Test
    fun isoIsToIsoString() {
        assertEquals("2026-01-02T03:04:05.006Z", Iso.of(Instant.parse("2026-01-02T03:04:05.006789Z")))
        assertEquals("2026-01-02T03:04:05.000Z", Iso.of(Instant.parse("2026-01-02T03:04:05Z")))
    }
}
