package io.github.chinmay28.todomatrix

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.chinmay28.todomatrix.core.Conflict
import io.github.chinmay28.todomatrix.core.Failover
import io.github.chinmay28.todomatrix.core.FailoverAction
import io.github.chinmay28.todomatrix.core.FailoverStep
import io.github.chinmay28.todomatrix.core.PhoneSync
import io.github.chinmay28.todomatrix.core.ProbeOutcome
import io.github.chinmay28.todomatrix.core.Reasons
import io.github.chinmay28.todomatrix.core.ServerEntry
import io.github.chinmay28.todomatrix.core.ServerList
import io.github.chinmay28.todomatrix.core.ServerOrigin
import io.github.chinmay28.todomatrix.core.ServerProbe
import io.github.chinmay28.todomatrix.core.SyncFailure
import io.github.chinmay28.todomatrix.core.SyncSettings
import io.github.chinmay28.todomatrix.core.SyncWords
import io.github.chinmay28.todomatrix.core.Task
import io.github.chinmay28.todomatrix.core.TaskBook
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** What the screen shows of the phone mode's sync (src/sync/engine.ts `SyncStatus`). */
data class SyncStatus(
    val enabled: Boolean = false,
    /** The address as it was typed, to offer again. */
    val address: String = "",
    /** What the server is called while sync is on. */
    val label: String? = null,
    /** The server sync has moved to because [label] could not be reached; null while on its own. */
    val fallback: String? = null,
    /** How many other servers sync can move to ("Connect to a server"'s list). */
    val spares: Int = 0,
    val syncing: Boolean = false,
    val lastSyncAt: Long? = null,
    val failure: SyncFailure? = null,
    val conflicts: List<Conflict> = emptyList(),
)

/**
 * Carries the phone mode's sync: the request and the clock around
 * [PhoneSync], which decides everything (what to send, what an answer
 * changes, what a conflict is). This is src/sync/engine.ts's scheduling,
 * for the phone:
 *
 * - an exchange when sync is turned on, when the app comes to the front,
 *   every [PhoneSync.INTERVAL_MS] while it stays there, a moment
 *   ([PhoneSync.DEBOUNCE_MS]) after a change, and on "Sync now";
 * - one request at a time — a change made during one is sent by the next;
 * - a failure changes nothing on the phone, which goes on working by itself
 *   and catches up at the next exchange that works. A server that went away
 *   is found again by the timer, so no network-state permission is needed;
 * - **failover**: an exchange is also a probe of its server ([Failover], the
 *   same policy as the server mode's). Two in a row that get no answer (or a
 *   5xx) declare it unreachable, and sync moves to the first of the other
 *   servers — "Connect to a server"'s list, in order
 *   ([SyncSettings.candidates]) — that answers a probe, announced and
 *   journalled through [Failovers]. It stays there (no fail-back) until
 *   sync is turned on again. When none answers nothing is announced: the
 *   phone mode is meant to work with no network at all, and the Sync
 *   section already says the server cannot be reached.
 *
 * Everything here but the request itself runs on the main thread, like every
 * other change to the tasks.
 */
class SyncRunner(
    private val book: TaskBook,
    private val sync: PhoneSync,
    private val store: SyncSettingsStore,
    private val servers: () -> ServerList = { ServerList() },
    private val failovers: Failovers? = null,
    private val probe: ServerProbe = ServerProbe(userAgent = "TodoMatrixApp/" + BuildConfig.VERSION_NAME),
) {
    private val main = Handler(Looper.getMainLooper())
    private val network = Executors.newSingleThreadExecutor { r -> Thread(r, "sync").apply { isDaemon = true } }
    private val probes = Executors.newCachedThreadPool { r -> Thread(r, "sync-probe").apply { isDaemon = true } }

    private var settings: SyncSettings = store.load()

    /** The servers sync may use, as last worked out, and where failover stands among them. */
    private var candidates: List<ServerEntry> = emptyList()
    private var failover = Failover(0)

    var status by mutableStateOf(
        SyncStatus(
            enabled = settings.enabled,
            address = settings.address,
            label = settings.label,
            lastSyncAt = store.lastSyncAt,
            conflicts = sync.conflicts,
        ),
    )
        private set

    private var running = false
    private var again = false
    private var front = false

    private val tick = Runnable { syncNow() }
    private val soon = Runnable { syncNow() }

    init {
        if (settings.enabled) refresh()
        // Every change to the tasks, however made (a screen, the widget's
        // add, an import), is counted at once and sent a moment later.
        book.listen {
            main.post {
                val changed = try {
                    sync.noteChange()
                } catch (_: IOException) {
                    false
                }
                if (changed) {
                    status = status.copy(conflicts = sync.conflicts)
                    if (settings.enabled) {
                        main.removeCallbacks(soon)
                        main.postDelayed(soon, PhoneSync.DEBOUNCE_MS)
                    }
                }
            }
        }
    }

    /** The app came to the front: exchange now, and keep doing so while it stays. */
    fun start() {
        front = true
        syncNow()
    }

    /** The app left the front: the timer stops; a change still waiting to go is still sent. */
    fun stop() {
        front = false
        main.removeCallbacks(tick)
    }

    /** Exchange now if sync is on. Asked for during a request, it happens once more after it. */
    fun syncNow() {
        if (!settings.enabled) return
        val list = refresh()
        if (list.isEmpty()) return
        if (running) {
            again = true
            return
        }
        main.removeCallbacks(soon)
        main.removeCallbacks(tick)
        if (failover.phase == Failover.Phase.WATCHING) {
            val at = failover.active
            exchange(list[at].origin) { failure, outcome ->
                status = status.copy(failure = failure)
                if (settings.enabled && list == candidates) {
                    step(failover.next(mapOf(at to outcome), list, System.currentTimeMillis()), list)
                } else {
                    after()
                }
            }
        } else {
            // Its server was declared unreachable: probe the others (or, with none
            // answering, all of them) rather than exchange.
            running = true
            status = status.copy(syncing = true)
            val targets = failover.targets(list.size).associateWith { list[it].origin }
            probes.execute {
                val results = probe.probeAll(targets, probes)
                main.post {
                    running = false
                    status = status.copy(syncing = false)
                    if (settings.enabled && list == candidates) {
                        step(failover.next(results, list, System.currentTimeMillis()), list)
                    } else {
                        after()
                    }
                }
            }
        }
    }

    /** Works the candidates out again (the server list may have changed); a change starts failover over. */
    private fun refresh(): List<ServerEntry> {
        val list = settings.candidates(servers())
        if (list != candidates) {
            candidates = list
            failover = Failover(settings.current(list))
            status = status.copy(fallback = fallbackLabel(), spares = (list.size - 1).coerceAtLeast(0))
        }
        return list
    }

    private fun fallbackLabel(): String? = candidates.getOrNull(failover.active)?.takeIf { failover.active != 0 }?.label

    /** What failover says after an exchange or a probe round. */
    private fun step(s: FailoverStep, list: List<ServerEntry>) {
        failover = s.state
        when (val a = s.action) {
            is FailoverAction.SwitchTo -> {
                moveTo(list[a.index])
                failovers?.record(a.event.copy(sync = true))
                syncNow()
                return
            }
            is FailoverAction.FailBack -> {
                moveTo(list[a.index])
                syncNow()
                return
            }
            FailoverAction.Search, FailoverAction.Recovered -> {
                syncNow()
                return
            }
            FailoverAction.Reprobe -> {
                if (again) {
                    again = false
                    syncNow()
                } else if (front) {
                    main.postDelayed(tick, s.delayMs)
                }
                return
            }
            // Nothing is announced when no server answers: see the class comment.
            FailoverAction.Keep, is FailoverAction.NoneReachable -> after()
        }
    }

    /** Sync now uses [entry], and remembers it. */
    private fun moveTo(entry: ServerEntry) {
        settings = settings.copy(using = if (entry == candidates.firstOrNull()) "" else entry.address)
        store.save(settings)
        status = status.copy(fallback = fallbackLabel())
    }

    /** The next exchange: at once if one was asked for meanwhile, else on the timer while in front. */
    private fun after() {
        if (again) {
            again = false
            syncNow()
        } else if (front && settings.enabled) {
            main.postDelayed(tick, PhoneSync.INTERVAL_MS)
        }
    }

    /**
     * Turns sync on with the server at [address] — only if one exchange with
     * it works, so a mistyped address never leaves sync "on" and silent.
     * [onResult] hears null, or why not. The first exchange is a merge: what
     * is on the phone and what is on the server are both kept.
     */
    fun enable(address: String, onResult: (String?) -> Unit) {
        val server = ServerOrigin.parse(address).getOrElse {
            onResult(it.message ?: "That is not an address.")
            return
        }
        if (running) {
            onResult(SyncWords.failureWhy(SyncFailure.FAILED, server.label))
            return
        }
        exchange(server) { failure, _ ->
            if (failure != null) {
                onResult(SyncWords.failureWhy(failure, server.label))
            } else {
                // Turning it on starts on this server, whatever sync moved to before.
                settings = SyncSettings(enabled = true, address = address.trim())
                store.save(settings)
                candidates = emptyList()
                refresh()
                status = status.copy(enabled = true, address = settings.address, label = settings.label, failure = null)
                if (front) main.postDelayed(tick, PhoneSync.INTERVAL_MS)
                onResult(null)
            }
        }
    }

    /** Turns sync off. Nothing is deleted, here or on the server; the address is remembered. */
    fun disable() {
        settings = settings.copy(enabled = false, using = "")
        store.save(settings)
        candidates = emptyList()
        failover = Failover(0)
        again = false
        main.removeCallbacks(tick)
        main.removeCallbacks(soon)
        status = status.copy(enabled = false, label = null, failure = null, fallback = null)
    }

    /** Settles a conflict by keeping [version] (null: the deletion), and sends the pick. */
    fun keep(id: String, version: Task?) {
        sync.keep(id, version)
        status = status.copy(conflicts = sync.conflicts)
        syncNow()
    }

    /**
     * One exchange with [server]; [done] hears how it went, on the main
     * thread: the failure (null: it worked), and what that says about
     * whether the server is there ([SyncSettings.reachability]).
     */
    private fun exchange(server: ServerOrigin, done: (SyncFailure?, ProbeOutcome) -> Unit) {
        running = true
        status = status.copy(syncing = true)
        val finish = { failure: SyncFailure?, outcome: ProbeOutcome ->
            running = false
            if (failure == null) {
                val now = System.currentTimeMillis()
                store.lastSyncAt = now
                status = status.copy(syncing = false, lastSyncAt = now, conflicts = sync.conflicts)
            } else {
                status = status.copy(syncing = false, conflicts = sync.conflicts)
            }
            done(failure, outcome)
        }
        val body = try {
            sync.outgoing()
        } catch (_: IOException) {
            finish(SyncFailure.FAILED, ProbeOutcome.Healthy)
            return
        }
        network.execute {
            var why = ""
            val answer = try {
                post("$server${PhoneSync.EXCHANGE_PATH}", body)
            } catch (e: IOException) {
                why = ServerProbe.reasonOf(e)
                null
            } catch (_: RuntimeException) {
                // A URL the platform will not open, or cleartext it refuses.
                why = Reasons.FAILED
                null
            }
            main.post {
                val failure = when {
                    answer == null -> SyncFailure.UNREACHABLE
                    answer.first != HttpURLConnection.HTTP_OK -> PhoneSync.failure(answer.first)
                    else -> try {
                        sync.incoming(answer.second)
                    } catch (_: IOException) {
                        SyncFailure.FAILED
                    }
                }
                finish(failure, SyncSettings.reachability(failure, answer?.first ?: 0, why))
            }
        }
    }

    /** The one request sync makes: this phone's copy up, the server's back. */
    private fun post(url: String, body: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            val bytes = body.toByteArray(Charsets.UTF_8)
            c.requestMethod = "POST"
            c.connectTimeout = CONNECT_TIMEOUT_MS
            c.readTimeout = READ_TIMEOUT_MS
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept", "application/json")
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val status = c.responseCode
            if (status != HttpURLConnection.HTTP_OK) return status to ""
            val out = ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_ANSWER_BYTES) throw IOException("answer too large")
                }
            }
            return status to out.toString("UTF-8")
        } finally {
            c.disconnect()
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 20_000
        const val MAX_ANSWER_BYTES = 16 shl 20
    }
}
