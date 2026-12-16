package io.github.chinmay28.todomatrix.core

import java.util.UUID

/**
 * Syncing To Do Matrix instances — the merge, and nothing else. This is
 * scripts/sync-core.mjs, ported: the phone mode is an instance like any
 * browser, and must decide exactly as they and the server do. SyncCasesTest
 * runs the cases in src/test/resources/sync-cases.json, which the web suite
 * (src/sync/core.test.ts) writes from its own answers, so the two cannot
 * drift apart. Read the contract at the top of sync-core.mjs; in short:
 *
 * - a task carries a version vector, and a copy that has seen everything
 *   another has replaces it;
 * - a deletion is a version too (`task == null`);
 * - two copies that each hold a change the other has not seen, and differ,
 *   are *both* kept until a person picks one ([Sync.resolve]), and the pick
 *   travels as an ordinary newer version;
 * - folding the same state in twice changes nothing.
 *
 * Nothing here does I/O. [PhoneSync] keeps a replica beside the phone's
 * tasks; the app carries it to a server and back.
 */

/** How one version vector stands to another. */
enum class Order { EQUAL, NEWER, OLDER, CONCURRENT }

/** One copy of a task at one version; [task] null is a deletion. [vv]: instance id → changes made, keys sorted. */
data class Version(val vv: Map<String, Long>, val task: Task?)

/** One task's versions: one, or several none of which is older than another. The first is the one this instance shows. */
data class SyncRecord(val id: String, val versions: List<Version>)

/** Everything one instance holds, records sorted by id. */
data class Replica(val instance: String, val records: List<SyncRecord>) {
    companion object {
        fun empty(instance: String) = Replica(instance, emptyList())
    }
}

/** What a task list is to do: [from] is what it must still hold for the change to apply. */
data class Change(val id: String, val from: Task?, val to: Task?)

/** A task changed in two places while they were apart: its versions (null: deleted), this instance's first. */
data class Conflict(val id: String, val title: String, val versions: List<Task?>)

object Sync {
    /** The version of what an exchange carries and of the stored replica. */
    const val FORMAT = 1

    private val INSTANCE = Regex("[A-Za-z0-9._-]{1,64}")
    private const val MAX_SAFE_INTEGER = 9007199254740991.0

    // -- version vectors ------------------------------------------------------

    /** How [a] stands to [b]: NEWER when a has seen everything b has and more. */
    fun compare(a: Map<String, Long>, b: Map<String, Long>): Order {
        val ahead = a.any { (k, n) -> n > (b[k] ?: 0) }
        val behind = b.any { (k, n) -> n > (a[k] ?: 0) }
        return when {
            ahead && behind -> Order.CONCURRENT
            ahead -> Order.NEWER
            behind -> Order.OLDER
            else -> Order.EQUAL
        }
    }

    /** A version that has seen everything either has. */
    fun mergeVV(a: Map<String, Long>, b: Map<String, Long>): Map<String, Long> {
        val out = LinkedHashMap<String, Long>()
        for (k in (a.keys + b.keys).sorted()) out[k] = maxOf(a[k] ?: 0, b[k] ?: 0)
        return out
    }

    /** [a] with one more change by [instance]. */
    fun bump(a: Map<String, Long>, instance: String): Map<String, Long> = mergeVV(a, mapOf(instance to (a[instance] ?: 0) + 1))

    // -- deciding -------------------------------------------------------------

    /**
     * Folds [v] into [versions] — the whole of the deciding (sync-core.mjs
     * `fold`): older than, or one of, what is held → nothing changes; says
     * the same as one held → joined at a version that has seen both; newer
     * → takes the place of what it follows; otherwise kept beside them, a
     * conflict until [resolve].
     */
    fun fold(versions: List<Version>, v: Version): List<Version> {
        for (e in versions) {
            val order = compare(v.vv, e.vv)
            if (order == Order.OLDER || (order == Order.EQUAL && e.task == v.task)) return versions
        }
        val twin = versions.indexOfFirst { it.task == v.task }
        if (twin != -1) {
            val joined = Version(mergeVV(versions[twin].vv, v.vv), versions[twin].task)
            return versions.flatMapIndexed { i, e ->
                when {
                    i == twin -> listOf(joined)
                    compare(e.vv, joined.vv) == Order.OLDER -> emptyList()
                    else -> listOf(e)
                }
            }
        }
        val out = ArrayList<Version>()
        var placed = false
        for (e in versions) {
            if (compare(e.vv, v.vv) != Order.OLDER) {
                out += e
            } else if (!placed) {
                out += v
                placed = true
            }
        }
        if (!placed) out += v
        return out
    }

    private fun settle(versions: List<Version>): List<Version> = versions.fold(emptyList(), ::fold)

    private fun shown(record: SyncRecord?): Task? = record?.versions?.firstOrNull()?.task

    private fun withRecords(replica: Replica, records: Map<String, SyncRecord>) =
        Replica(replica.instance, records.values.sortedBy { it.id })

    private fun recordMap(replica: Replica): LinkedHashMap<String, SyncRecord> =
        replica.records.associateByTo(LinkedHashMap()) { it.id }

    // -- replicas -------------------------------------------------------------

    /**
     * Counts what this instance changed since the replica was last brought
     * up to date, by comparing it with the task list as it is now — so no
     * way of changing the list can go uncounted. Returns [replica] itself
     * when there was nothing to count.
     */
    fun track(replica: Replica, tasks: List<Task>): Replica {
        val records = recordMap(replica)
        // A list naming one id twice: the later row, at the earlier one's place.
        val listed = LinkedHashMap<String, Task>()
        for (t in tasks) listed[t.id] = t
        var counted = false
        for (record in replica.records) {
            val first = record.versions.firstOrNull() ?: continue
            val now = listed[record.id]
            if (first.task == now) continue
            val mine = Version(bump(first.vv, replica.instance), now)
            records[record.id] = SyncRecord(record.id, settle(listOf(mine) + record.versions.drop(1)))
            counted = true
        }
        for ((id, task) in listed) {
            if (records.containsKey(id)) continue
            records[id] = SyncRecord(id, listOf(Version(bump(emptyMap(), replica.instance), task)))
            counted = true
        }
        return if (counted) withRecords(replica, records) else replica
    }

    data class Merged(val replica: Replica, val changes: List<Change>)

    /**
     * Folds another instance's state into this one: the replica as it now
     * stands, and what the task list is to do about it ([applyChanges]).
     * [track] first, so that what this instance changed counts as its own.
     */
    fun merge(replica: Replica, remote: Replica): Merged {
        val records = recordMap(replica)
        val changes = ArrayList<Change>()
        for (theirs in remote.records) {
            val mine = records[theirs.id]
            val versions = theirs.versions.fold(mine?.versions ?: emptyList(), ::fold)
            if (versions.isEmpty()) continue
            val next = SyncRecord(theirs.id, versions)
            records[theirs.id] = next
            if (shown(mine) != shown(next)) changes += Change(theirs.id, shown(mine), shown(next))
        }
        return Merged(withRecords(replica, records), changes.sortedBy { it.id })
    }

    /** The records with more than one version: what waits for someone to pick. */
    fun conflicts(replica: Replica): List<Conflict> = replica.records.filter { it.versions.size > 1 }.map { r ->
        Conflict(r.id, r.versions.firstOrNull { it.task != null }?.task?.title ?: "", r.versions.map { it.task })
    }

    /**
     * Settles a conflict by keeping the version that says [keep] (null: the
     * deletion), as one more change by this instance that has seen every
     * version there was. Where no such version is held, nothing changes and
     * [replica] itself is returned.
     */
    fun resolve(replica: Replica, id: String, keep: Task?): Merged {
        val records = recordMap(replica)
        val record = records[id]
        val kept = record?.versions?.firstOrNull { it.task == keep }
        if (record == null || kept == null || record.versions.size < 2) return Merged(replica, emptyList())
        val seen = record.versions.fold(emptyMap<String, Long>()) { vv, v -> mergeVV(vv, v.vv) }
        records[id] = SyncRecord(id, listOf(Version(bump(seen, replica.instance), kept.task)))
        val from = shown(record)
        return Merged(withRecords(replica, records), if (from == kept.task) emptyList() else listOf(Change(id, from, kept.task)))
    }

    /**
     * Applies a merge's changes to a task list. A task that is no longer
     * what the change says it was ([Change.from]) is left as it is — the
     * next [track] counts that as this instance's own, newer change. Tasks
     * keep their order; an arriving one goes in by its creation time, then
     * its id.
     */
    fun applyChanges(tasks: List<Task>, changes: List<Change>): List<Task> {
        if (changes.isEmpty()) return tasks
        val byId = LinkedHashMap<String, Change>()
        for (c in changes) byId[c.id] = c
        val held = tasks.mapTo(HashSet()) { it.id }
        val out = ArrayList<Task>()
        for (t in tasks) {
            val c = byId[t.id]
            if (c == null || t != c.from) out += t else if (c.to != null) out += c.to
        }
        val arriving = changes
            .filter { it.from == null && it.to != null && it.id !in held }
            .map { it.to!! }
            .sortedWith(compareBy<Task> { it.createdAt }.thenBy { it.id })
        for (t in arriving) {
            val at = out.indexOfFirst { o -> compareValuesBy(o, t, { it.createdAt }, { it.id }) > 0 }
            if (at == -1) out += t else out.add(at, t)
        }
        return out
    }

    // -- the replica as JSON --------------------------------------------------

    /** `{ "format": 1, "instance": "…", "records": [ { "id", "versions": [ { "vv", "task" } ] } ] }`, for [Json.stringify]. */
    fun encode(replica: Replica): Map<String, Any?> = linkedMapOf(
        "format" to FORMAT,
        "instance" to replica.instance,
        "records" to replica.records.map { r ->
            linkedMapOf(
                "id" to r.id,
                "versions" to r.versions.map { v -> linkedMapOf("vv" to v.vv, "task" to v.task?.toJson()) },
            )
        },
    )

    sealed class Decoded {
        data class Ok(val replica: Replica) : Decoded()

        /** Not a replica at all. */
        data object Invalid : Decoded()

        /** A replica in a later format: update both. */
        data object WrongFormat : Decoded()
    }

    /**
     * Reads a replica out of parsed JSON ([Json.parse]). Strict about the
     * envelope, lenient about rows: what is not a record or a version is
     * dropped.
     */
    fun decode(value: Any?): Decoded {
        if (value !is Map<*, *>) return Decoded.Invalid
        val format = value["format"] as? Double ?: return Decoded.Invalid
        if (format != FORMAT.toDouble()) return Decoded.WrongFormat
        val instance = value["instance"] as? String ?: return Decoded.Invalid
        val rows = value["records"] as? List<*> ?: return Decoded.Invalid
        if (!INSTANCE.matches(instance)) return Decoded.Invalid
        val records = LinkedHashMap<String, SyncRecord>()
        for (row in rows) {
            if (row !is Map<*, *>) continue
            val id = row["id"] as? String ?: continue
            val versions = row["versions"] as? List<*> ?: continue
            val read = settle(versions.mapNotNull { decodeVersion(id, it) })
            if (read.isNotEmpty()) records[id] = SyncRecord(id, ((records[id]?.versions ?: emptyList()) + read).fold(emptyList(), ::fold))
        }
        return Decoded.Ok(withRecords(Replica(instance, emptyList()), records))
    }

    private fun decodeVersion(id: String, value: Any?): Version? {
        if (value !is Map<*, *>) return null
        val raw = value["vv"] as? Map<*, *> ?: return null
        if (!value.containsKey("task")) return null
        val task = value["task"]?.let { Task.fromJson(it)?.takeIf { t -> t.id == id } ?: return null }
        var vv = emptyMap<String, Long>()
        for ((k, n) in raw) {
            if (k is String && INSTANCE.matches(k) && n is Double && n > 0 && n <= MAX_SAFE_INTEGER && n == Math.floor(n)) {
                vv = mergeVV(vv, mapOf(k to n.toLong()))
            }
        }
        // A version nobody made is not one.
        if (vv.isEmpty()) return null
        return Version(vv, task)
    }

    /** A new instance id: [prefix] and a random UUID. */
    fun newInstance(prefix: String): String = "$prefix-${UUID.randomUUID()}"
}
