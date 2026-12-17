package io.github.chinmay28.todomatrix

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.util.AtomicFile
import io.github.chinmay28.todomatrix.core.AppMode
import io.github.chinmay28.todomatrix.core.ModeState
import io.github.chinmay28.todomatrix.core.PhoneSync
import io.github.chinmay28.todomatrix.core.ServerList
import io.github.chinmay28.todomatrix.core.SyncSettings
import io.github.chinmay28.todomatrix.core.TaskBook
import io.github.chinmay28.todomatrix.core.TaskFile
import java.io.File
import java.io.FileNotFoundException

/**
 * The process: one [TaskBook] (the phone mode's tasks), shared by the
 * screens and the widget, the remembered mode, and the phone mode's sync
 * with a server ([SyncRunner]; off until turned on). Every change to the
 * tasks redraws the widget.
 */
class TodoMatrixApp : Application() {
    val tasks: TaskBook by lazy {
        TaskBook(TaskFileStore(File(filesDir, TaskFileStore.NAME))).also { book ->
            book.listen { CountsWidget.refresh(this) }
        }
    }

    val modes: ModeStore by lazy { ModeStore(this) }

    /** The failover journal, the in-app notice and the notification, for the server mode and the phone mode's sync alike. */
    val failovers: Failovers by lazy { Failovers(this) }

    /**
     * The phone mode's sync. Its bookkeeping is files/sync.json, beside the
     * tasks and never in them: tasks.json stays a backup file, byte for byte.
     * It fails over to the servers of "Connect to a server" in their order.
     */
    val sync: SyncRunner by lazy {
        SyncRunner(
            tasks,
            PhoneSync(tasks, TaskFileStore(File(filesDir, SYNC_NAME), "sync")),
            SyncSettingsStore(this),
            servers = { modes.load().servers },
            failovers = failovers,
        )
    }

    companion object {
        const val SYNC_NAME = "sync.json"

        fun of(context: Context): TodoMatrixApp = context.applicationContext as TodoMatrixApp
    }
}

/**
 * The phone mode's tasks on disk: files/tasks.json, a To Do Matrix backup
 * file ([io.github.chinmay28.todomatrix.core.Backup]) rewritten whole after
 * every change, atomically, so a crash leaves the old file or the new one,
 * never half of either. The sync bookkeeping (files/sync.json) is kept the
 * same way; [stem] names what a file that does not read is set aside as.
 */
class TaskFileStore(private val file: File, private val stem: String = "tasks") : TaskFile {
    private val atomic = AtomicFile(file)

    // Only "there is no file" reads as no tasks. Any other failure is thrown:
    // starting empty would write that emptiness over the tasks at the next change.
    override fun read(): String? = try {
        atomic.readFully().toString(Charsets.UTF_8)
    } catch (_: FileNotFoundException) {
        null
    }

    override fun write(text: String) {
        val out = atomic.startWrite()
        try {
            out.write(text.toByteArray(Charsets.UTF_8))
            atomic.finishWrite(out)
        } catch (e: Exception) {
            atomic.failWrite(out)
            throw e
        }
    }

    override fun quarantine() {
        if (file.exists()) file.renameTo(File(file.parentFile, "$stem.unreadable-${System.currentTimeMillis()}.json"))
    }

    companion object {
        const val NAME = "tasks.json"
    }
}

/**
 * The remembered [ModeState], in the app's preferences. The servers are a
 * JSON list ([ServerList.encode]); a phone updated from a version with one
 * address starts with that address as the only entry. The address in use is
 * still written where that version kept it, so going back to it finds it.
 */
class ModeStore(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("mode", Context.MODE_PRIVATE)

    fun load(): ModeState = ModeState(
        mode = AppMode.of(prefs.getString(KEY_MODE, null)),
        servers = ServerList.decode(prefs.getString(KEY_SERVERS, null))
            ?: ServerList.migrate(prefs.getString(KEY_ADDRESS, "") ?: ""),
        legacyDone = prefs.getBoolean(KEY_LEGACY, false),
    )

    fun save(s: ModeState) {
        prefs.edit()
            .putString(KEY_MODE, s.mode?.id)
            .putString(KEY_SERVERS, s.servers.encode())
            .putString(KEY_ADDRESS, s.serverAddress)
            .putBoolean(KEY_LEGACY, s.legacyDone)
            .apply()
    }

    private companion object {
        const val KEY_MODE = "mode"
        const val KEY_ADDRESS = "server_address"
        const val KEY_SERVERS = "servers"
        const val KEY_LEGACY = "legacy_done"
    }
}

/** Whether the phone mode syncs and with which server ([SyncSettings]), and when it last did. */
class SyncSettingsStore(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("sync", Context.MODE_PRIVATE)

    fun load(): SyncSettings = SyncSettings(
        enabled = prefs.getBoolean(KEY_ENABLED, false),
        address = prefs.getString(KEY_ADDRESS, "") ?: "",
        using = prefs.getString(KEY_USING, "") ?: "",
    )

    fun save(s: SyncSettings) {
        prefs.edit().putBoolean(KEY_ENABLED, s.enabled).putString(KEY_ADDRESS, s.address).putString(KEY_USING, s.using).apply()
    }

    /** When an exchange last worked, in epoch milliseconds; null when none has. */
    var lastSyncAt: Long?
        get() = prefs.getLong(KEY_LAST, 0L).takeIf { it > 0L }
        set(value) {
            prefs.edit().putLong(KEY_LAST, value ?: 0L).apply()
        }

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_ADDRESS = "address"
        const val KEY_LAST = "last_sync_at"
        const val KEY_USING = "using"
    }
}
