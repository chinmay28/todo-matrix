package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The cases shared with the web app: sync-cases.json is written by
 * src/sync/core.test.ts from scripts/sync-core.mjs's and src/sync/words.ts's
 * own answers (and that suite fails if the file is not exactly those), and
 * every one of them must come out the same here. Change the merge or a
 * sentence on one side and both suites fail.
 */
class SyncCasesTest {
    private val cases = Json.parse(javaClass.getResource("/sync-cases.json")!!.readText()) as Map<*, *>

    private fun list(name: String) = (cases[name] as List<*>).map { it as Map<*, *> }

    /** JSON as parsed: every number a Double, so what was written here compares with what was read. */
    private fun canon(v: Any?): Any? = when (v) {
        is Map<*, *> -> v.entries.associate { it.key to canon(it.value) }
        is List<*> -> v.map(::canon)
        is Number -> v.toDouble()
        else -> v
    }

    private fun replica(v: Any?): Replica = (Sync.decode(v) as Sync.Decoded.Ok).replica

    private fun task(v: Any?): Task? = v?.let { Task.fromJson(it)!! }

    private fun tasks(v: Any?): List<Task> = (v as List<*>).map { Task.fromJson(it)!! }

    private fun change(c: Change) = linkedMapOf("id" to c.id, "from" to c.from?.toJson(), "to" to c.to?.toJson())

    private fun merged(m: Sync.Merged) = linkedMapOf("replica" to Sync.encode(m.replica), "changes" to m.changes.map(::change))

    private fun check(c: Map<*, *>, actual: Any?) = assertEquals(c["name"] as String, canon(c["expect"]), canon(actual))

    @Test
    fun merge() {
        val all = list("merge")
        assertTrue(all.size >= 20)
        for (c in all) check(c, merged(Sync.merge(replica(c["replica"]), replica(c["remote"]))))
    }

    @Test
    fun mergingTheSameStateAgainChangesNothing() {
        for (c in list("merge")) {
            val once = Sync.merge(replica(c["replica"]), replica(c["remote"]))
            val twice = Sync.merge(once.replica, replica(c["remote"]))
            assertEquals(c["name"] as String, once.replica, twice.replica)
            assertEquals(c["name"] as String, emptyList<Change>(), twice.changes)
        }
    }

    @Test
    fun track() {
        val all = list("track")
        assertTrue(all.size >= 8)
        for (c in all) {
            val out = Sync.track(replica(c["replica"]), tasks(c["tasks"]))
            check(c, Sync.encode(out))
            // At rest afterwards: the replica it was given, not a copy.
            assertSame(c["name"] as String, out, Sync.track(out, tasks(c["tasks"])))
        }
    }

    @Test
    fun resolve() {
        val all = list("resolve")
        assertTrue(all.size >= 8)
        for (c in all) check(c, merged(Sync.resolve(replica(c["replica"]), c["id"] as String, task(c["keep"]))))
    }

    /**
     * One conflict settled on two devices before they are next in touch: a
     * pick is the versions seen, merged, *and one more change by the device
     * that picked*. Different picks are therefore concurrent and asked about
     * again, and the same pick twice is joined — never two tasks at one
     * version number, which neither device could ever notice.
     */
    @Test
    fun picksMadeApart() {
        val all = list("picks")
        assertTrue(all.size >= 4)
        for (c in all) {
            val name = c["name"] as String
            val pickedA = Sync.resolve(replica(c["a"]), c["id"] as String, task(c["keepA"])).replica
            val pickedB = Sync.resolve(replica(c["b"]), c["id"] as String, task(c["keepB"])).replica
            assertEquals(name, Order.CONCURRENT, Sync.compare(pickedA.records[0].versions.single().vv, pickedB.records[0].versions.single().vv))
            var server = Replica.empty("s")
            var a = pickedA
            var b = pickedB
            repeat(3) {
                server = Sync.merge(server, a).replica
                a = Sync.merge(a, server).replica
                server = Sync.merge(server, b).replica
                b = Sync.merge(b, server).replica
            }
            check(
                c,
                linkedMapOf(
                    "pickedA" to Sync.encode(pickedA),
                    "pickedB" to Sync.encode(pickedB),
                    "a" to Sync.encode(a),
                    "b" to Sync.encode(b),
                    "server" to Sync.encode(server),
                ),
            )
            val same = task(c["keepA"]) == task(c["keepB"])
            for (r in listOf(a, b, server)) assertEquals(name, if (same) 0 else 1, Sync.conflicts(r).size)
            if (same) assertEquals(name, a.records, b.records) else assertEquals(name, a.records[0].versions.toSet(), b.records[0].versions.toSet())
        }
    }

    @Test
    fun applyChanges() {
        val all = list("apply")
        assertTrue(all.size >= 10)
        for (c in all) {
            val changes = (c["changes"] as List<*>).map { it as Map<*, *> }.map { Change(it["id"] as String, task(it["from"]), task(it["to"])) }
            check(c, Sync.applyChanges(tasks(c["tasks"]), changes).map(Task::toJson))
            // The reducer's Sync action is the same thing.
            assertEquals(Sync.applyChanges(tasks(c["tasks"]), changes), Store.reduce(State(tasks(c["tasks"])), Action.Sync(changes)).tasks)
        }
    }

    @Test
    fun conflicts() {
        for (c in list("conflicts")) {
            check(
                c,
                Sync.conflicts(replica(c["replica"])).map { k ->
                    linkedMapOf("id" to k.id, "title" to k.title, "versions" to k.versions.map { it?.toJson() })
                },
            )
        }
    }

    @Test
    fun decode() {
        val all = list("decode")
        assertTrue(all.size >= 12)
        for (c in all) {
            val actual = when (val out = Sync.decode(c["input"])) {
                is Sync.Decoded.Ok -> linkedMapOf("ok" to true, "replica" to Sync.encode(out.replica))
                Sync.Decoded.Invalid -> linkedMapOf("ok" to false, "error" to "invalid")
                Sync.Decoded.WrongFormat -> linkedMapOf("ok" to false, "error" to "format")
            }
            check(c, actual)
        }
    }

    @Test
    fun encodeWritesWhatTheWebAppWrites() {
        // Byte for byte: a replica read from the file goes back out as JSON.stringify wrote it.
        for (c in list("merge")) {
            val expected = Json.stringify((c["expect"] as Map<*, *>)["replica"])
            assertEquals(expected, Json.stringify(Sync.encode(replica((c["expect"] as Map<*, *>)["replica"]))))
        }
    }

    // -- words ----------------------------------------------------------------

    private fun say(fn: String, a: List<*>): String = when (fn) {
        "noticeText" -> SyncWords.noticeText((a[0] as Double).toInt(), a[1] as String)
        "conflictWhat" -> SyncWords.conflictWhat((a[0] as List<*>).map(::task), a[1] as String)
        "versionLabel" -> SyncWords.versionLabel((a[0] as Double).toInt(), a[1] as String)
        "versionTitle" -> SyncWords.versionTitle(task(a[0]))
        "versionDetail" -> SyncWords.versionDetail(task(a[0]))
        "keepLabel" -> SyncWords.keepLabel(task(a[0]))
        "whereText" -> SyncWords.whereText(a[0] as String?, a[1] as String)
        "offerText" -> SyncWords.offerText(a[0] as String)
        "statusText" -> SyncWords.statusText((a[0] as Double?)?.toLong(), a[1] as Boolean)
        "failureWhy" -> SyncWords.failureWhy(SyncFailure.of(a[0] as String)!!, a[1] as String)
        "failureText" -> SyncWords.failureText(SyncFailure.of(a[0] as String)!!, a[1] as String, a[2] as String)
        else -> throw AssertionError("src/sync/words.ts has $fn, which SyncWords does not")
    }

    @Test
    fun saysWhatTheWebAppSays() {
        val words = cases["words"] as Map<*, *>
        assertEquals(11, words.size)
        for ((fn, calls) in words) {
            for (call in (calls as List<*>).map { it as Map<*, *> }) {
                assertEquals("$fn(${call["args"]})", call["expect"], say(fn as String, call["args"] as List<*>))
            }
        }
    }

    @Test
    fun thePhoneCallsItselfAPhone() {
        assertEquals("On this phone", SyncWords.versionLabel(0))
        assertEquals("Your tasks are kept only on this phone.", SyncWords.whereText(null))
    }

    // -- held to the web app's source -----------------------------------------

    @Test
    fun matchesTheWebAppsConstants() {
        val core = File("../../../scripts/sync-core.mjs").readText()
        assertTrue(core.contains("export const FORMAT = ${Sync.FORMAT};"))
        val engine = File("../../../src/sync/engine.ts").readText()
        assertTrue(engine.contains("export const INTERVAL_MS = 30_000;"))
        assertTrue(engine.contains("export const DEBOUNCE_MS = 1_500;"))
        assertEquals(30_000L, PhoneSync.INTERVAL_MS)
        assertEquals(1_500L, PhoneSync.DEBOUNCE_MS)
        val serve = File("../../../scripts/serve.mjs").readText()
        assertTrue(serve.contains("pathname !== '${PhoneSync.EXCHANGE_PATH}'"))
        val failures = File("../../../src/sync/words.ts").readText().substringAfter("export type SyncFailure =").substringBefore(";")
        assertEquals(SyncFailure.entries.map { it.id }, Regex("'([a-z]+)'").findAll(failures).map { it.groupValues[1] }.toList())
    }
}
