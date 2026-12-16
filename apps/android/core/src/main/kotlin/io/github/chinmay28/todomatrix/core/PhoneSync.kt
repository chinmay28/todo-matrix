package io.github.chinmay28.todomatrix.core

/**
 * The phone mode as a syncing instance: a [Replica] kept beside the tasks,
 * in a file of its own, and the two halves of an exchange around the
 * request the app makes — [outgoing] is what to send, [incoming] takes the
 * answer. This is src/sync/engine.ts's part of the work, without the clock
 * and the network, which are the app's.
 *
 * The tasks stay exactly where and what they were ([TaskBook], tasks.json —
 * still a backup file, byte for byte): versions, deletions, this phone's
 * instance id and waiting conflicts are all in the replica's file, so an
 * exported backup carries none of it.
 *
 * - **Every change is counted**, however it was made: before anything is
 *   sent, [Sync.track] compares the book's tasks with the replica.
 * - **Tasks are written before the replica.** A process killed between the
 *   two leaves tasks that are ahead of their bookkeeping, which the next
 *   track reads as a local change saying what the server already says —
 *   joined, never asked about.
 * - **An edit made while a request is out is never written over**: the
 *   changes a merge brings apply only where the task is still as the merge
 *   saw it ([Action.Sync]).
 *
 * A replica file that does not read is set aside and a new instance begun;
 * the tasks are untouched, and the next exchange is then a first one — a
 * merge. Thread-safe.
 */
class PhoneSync(
    private val book: TaskBook,
    private val file: TaskFile,
    private val newInstance: () -> String = { Sync.newInstance("phone") },
) {
    /** Whether the replica file was unreadable and set aside. */
    var quarantined = false
        private set

    private var saved = false

    /** Set while a merge's changes go into the book, whose listeners must not count them as this phone's. */
    private var applying = false

    // After the three above: load() sets them, and initializers run in order.
    private var replica: Replica = load()

    /** Tasks changed here and on another device while apart, waiting for a pick. */
    @Volatile
    var conflicts: List<Conflict> = Sync.conflicts(Sync.track(replica, book.state.tasks))
        private set

    /** Whether anything has ever been saved: false until sync is first used. */
    val begun: Boolean get() = synchronized(this) { saved }

    private fun load(): Replica {
        val text = file.read() ?: return Replica.empty(newInstance())
        val read = try {
            Sync.decode(Json.parse(text.removePrefix("﻿")))
        } catch (_: Json.ParseException) {
            Sync.Decoded.Invalid
        }
        if (read is Sync.Decoded.Ok) {
            saved = true
            return read.replica
        }
        file.quarantine()
        quarantined = true
        return Replica.empty(newInstance())
    }

    private fun save(next: Replica) {
        if (saved && next == replica) return
        file.write(Json.stringify(Sync.encode(next)))
        replica = next
        saved = true
    }

    /**
     * The tasks changed (or may have). Counts it at once, so a waiting
     * conflict shows the task as it now reads. True when there is something
     * new to send. Does nothing before sync has first been used.
     */
    fun noteChange(): Boolean = synchronized(this) {
        if (!saved || applying) return false
        val mine = Sync.track(replica, book.state.tasks)
        if (mine === replica) return false
        save(mine)
        conflicts = Sync.conflicts(mine)
        true
    }

    /**
     * What to send: this phone's replica as JSON, counted and saved first —
     * a version number the server has seen must never be given to a
     * different change later.
     */
    fun outgoing(): String = synchronized(this) {
        val mine = Sync.track(replica, book.state.tasks)
        save(mine)
        conflicts = Sync.conflicts(mine)
        Json.stringify(Sync.encode(mine))
    }

    /** Folds a server's answer (the body of a 200) in. Null when it was taken; otherwise why not. */
    fun incoming(body: String): SyncFailure? = synchronized(this) {
        val read = try {
            Sync.decode(Json.parse(body))
        } catch (_: Json.ParseException) {
            Sync.Decoded.Invalid
        }
        when (read) {
            Sync.Decoded.Invalid -> SyncFailure.UNSUPPORTED
            Sync.Decoded.WrongFormat -> SyncFailure.FORMAT
            is Sync.Decoded.Ok -> {
                commit(Sync.merge(Sync.track(replica, book.state.tasks), read.replica))
                null
            }
        }
    }

    /** Settles a conflict by keeping [version] (null: the deletion). The pick goes out with the next exchange. */
    fun keep(id: String, version: Task?) = synchronized(this) {
        commit(Sync.resolve(Sync.track(replica, book.state.tasks), id, version))
    }

    private fun commit(out: Sync.Merged) {
        if (out.changes.isNotEmpty()) {
            applying = true
            try {
                book.dispatch(Action.Sync(out.changes))
            } finally {
                applying = false
            }
        }
        save(out.replica)
        conflicts = Sync.conflicts(out.replica)
    }

    companion object {
        /** Where a server takes an exchange (scripts/serve.mjs). */
        const val EXCHANGE_PATH = "/api/sync/exchange"

        /** How often to exchange while the app is in front, and how soon after a change (src/sync/engine.ts). */
        const val INTERVAL_MS = 30_000L
        const val DEBOUNCE_MS = 1_500L

        /** What an answer's HTTP status means when it is not a success (src/sync/client.ts). */
        fun failure(status: Int): SyncFailure = when (status) {
            409 -> SyncFailure.FORMAT
            403 -> SyncFailure.REFUSED
            404, 405 -> SyncFailure.UNSUPPORTED
            else -> SyncFailure.FAILED
        }
    }
}

/**
 * Whether the phone syncs, and with which server: off until turned on, on
 * this phone. The address is kept as typed and read as the first screen
 * reads one ([ServerOrigin.parse]).
 *
 * When that server cannot be reached, sync fails over like the server mode
 * does ([Failover]), to the servers of "Connect to a server" in their order
 * ([candidates]) — they sync with each other, so any of them will do.
 * [using] is the address it moved to ("" while on its own); it stays there,
 * with no automatic fail-back, until sync is turned on again.
 */
data class SyncSettings(val enabled: Boolean = false, val address: String = "", val using: String = "") {
    /** The server, when the address reads as one. */
    val server: ServerOrigin? get() = ServerOrigin.parse(address).getOrNull().takeIf { address.isNotBlank() }

    /** What the screen calls the server while sync is on; null while it is off. */
    val label: String? get() = if (enabled) server?.label ?: address else null

    /**
     * The servers sync may use, in the order it tries them: its own first
     * (named as in the list, if it is there), then the list's others, each
     * once. Empty when its address does not read.
     */
    fun candidates(list: ServerList): List<ServerEntry> {
        val own = server ?: return emptyList()
        val first = list.entries.firstOrNull { it.origin == own } ?: ServerEntry(own)
        return listOf(first) + list.entries.filter { it.origin != own }
    }

    /** The index in [candidates] of the server in use: the one moved to, while it is still among them, else its own. */
    fun current(candidates: List<ServerEntry>): Int =
        candidates.indexOfFirst { it.address == using }.takeIf { using.isNotEmpty() && it >= 0 } ?: 0

    companion object {
        /**
         * What an exchange says about whether its server is there: no answer,
         * or a server error (HTTP 5xx), is a failed probe; any other answer —
         * a success, or a refusal that only that server's settings can change
         * — means it is reachable, and is shown, not routed around.
         */
        fun reachability(failure: SyncFailure?, status: Int, why: String): ProbeOutcome = when {
            failure == SyncFailure.UNREACHABLE -> ProbeOutcome.Failed(why)
            failure == SyncFailure.FAILED && status >= 500 -> ProbeOutcome.Failed(Reasons.http(status))
            else -> ProbeOutcome.Healthy
        }
    }
}
