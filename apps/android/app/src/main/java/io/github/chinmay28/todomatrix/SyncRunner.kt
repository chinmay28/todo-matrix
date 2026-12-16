package io.github.chinmay28.todomatrix

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.chinmay28.todomatrix.core.Conflict
import io.github.chinmay28.todomatrix.core.PhoneSync
import io.github.chinmay28.todomatrix.core.ServerOrigin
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
 *   is found again by the timer, so no network-state permission is needed.
 *
 * Everything here but the request itself runs on the main thread, like every
 * other change to the tasks.
 */
class SyncRunner(private val book: TaskBook, private val sync: PhoneSync, private val store: SyncSettingsStore) {
    private val main = Handler(Looper.getMainLooper())
    private val network = Executors.newSingleThreadExecutor { r -> Thread(r, "sync").apply { isDaemon = true } }

    private var settings: SyncSettings = store.load()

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
        val server = settings.server
        if (!settings.enabled || server == null) return
        if (running) {
            again = true
            return
        }
        main.removeCallbacks(soon)
        main.removeCallbacks(tick)
        exchange(server) { failure ->
            status = status.copy(failure = failure)
            if (again) {
                again = false
                syncNow()
            } else if (front && settings.enabled) {
                main.postDelayed(tick, PhoneSync.INTERVAL_MS)
            }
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
        exchange(server) { failure ->
            if (failure != null) {
                onResult(SyncWords.failureWhy(failure, server.label))
            } else {
                settings = SyncSettings(enabled = true, address = address.trim())
                store.save(settings)
                status = status.copy(enabled = true, address = settings.address, label = settings.label, failure = null)
                if (front) main.postDelayed(tick, PhoneSync.INTERVAL_MS)
                onResult(null)
            }
        }
    }

    /** Turns sync off. Nothing is deleted, here or on the server; the address is remembered. */
    fun disable() {
        settings = settings.copy(enabled = false)
        store.save(settings)
        again = false
        main.removeCallbacks(tick)
        main.removeCallbacks(soon)
        status = status.copy(enabled = false, label = null, failure = null)
    }

    /** Settles a conflict by keeping [version] (null: the deletion), and sends the pick. */
    fun keep(id: String, version: Task?) {
        sync.keep(id, version)
        status = status.copy(conflicts = sync.conflicts)
        syncNow()
    }

    /** One exchange with [server]; [done] hears how it went, on the main thread. */
    private fun exchange(server: ServerOrigin, done: (SyncFailure?) -> Unit) {
        running = true
        status = status.copy(syncing = true)
        val finish = { failure: SyncFailure? ->
            running = false
            if (failure == null) {
                val now = System.currentTimeMillis()
                store.lastSyncAt = now
                status = status.copy(syncing = false, lastSyncAt = now, conflicts = sync.conflicts)
            } else {
                status = status.copy(syncing = false, conflicts = sync.conflicts)
            }
            done(failure)
        }
        val body = try {
            sync.outgoing()
        } catch (_: IOException) {
            finish(SyncFailure.FAILED)
            return
        }
        network.execute {
            val answer = try {
                post("$server${PhoneSync.EXCHANGE_PATH}", body)
            } catch (_: IOException) {
                null
            } catch (_: RuntimeException) {
                // A URL the platform will not open, or cleartext it refuses.
                null
            }
            main.post {
                finish(
                    when {
                        answer == null -> SyncFailure.UNREACHABLE
                        answer.first != HttpURLConnection.HTTP_OK -> PhoneSync.failure(answer.first)
                        else -> try {
                            sync.incoming(answer.second)
                        } catch (_: IOException) {
                            SyncFailure.FAILED
                        }
                    },
                )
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
