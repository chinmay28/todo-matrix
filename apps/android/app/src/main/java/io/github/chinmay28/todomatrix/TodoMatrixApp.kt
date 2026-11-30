package io.github.chinmay28.todomatrix

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.util.AtomicFile
import io.github.chinmay28.todomatrix.core.AppMode
import io.github.chinmay28.todomatrix.core.ModeState
import io.github.chinmay28.todomatrix.core.TaskBook
import io.github.chinmay28.todomatrix.core.TaskFile
import java.io.File
import java.io.FileNotFoundException

/**
 * The process: one [TaskBook] (the phone mode's tasks), shared by the
 * screens and the widget, and the remembered mode. Every change to the tasks
 * redraws the widget.
 */
class TodoMatrixApp : Application() {
    val tasks: TaskBook by lazy {
        TaskBook(TaskFileStore(File(filesDir, TaskFileStore.NAME))).also { book ->
            book.listen { CountsWidget.refresh(this) }
        }
    }

    val modes: ModeStore by lazy { ModeStore(this) }

    companion object {
        fun of(context: Context): TodoMatrixApp = context.applicationContext as TodoMatrixApp
    }
}

/**
 * The phone mode's tasks on disk: files/tasks.json, a To Do Matrix backup
 * file ([io.github.chinmay28.todomatrix.core.Backup]) rewritten whole after
 * every change, atomically, so a crash leaves the old file or the new one,
 * never half of either.
 */
class TaskFileStore(private val file: File) : TaskFile {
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
        if (file.exists()) file.renameTo(File(file.parentFile, "tasks.unreadable-${System.currentTimeMillis()}.json"))
    }

    companion object {
        const val NAME = "tasks.json"
    }
}

/** The remembered [ModeState], in the app's preferences. */
class ModeStore(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("mode", Context.MODE_PRIVATE)

    fun load(): ModeState = ModeState(
        mode = AppMode.of(prefs.getString(KEY_MODE, null)),
        serverAddress = prefs.getString(KEY_ADDRESS, "") ?: "",
        legacyDone = prefs.getBoolean(KEY_LEGACY, false),
    )

    fun save(s: ModeState) {
        prefs.edit()
            .putString(KEY_MODE, s.mode?.id)
            .putString(KEY_ADDRESS, s.serverAddress)
            .putBoolean(KEY_LEGACY, s.legacyDone)
            .apply()
    }

    private companion object {
        const val KEY_MODE = "mode"
        const val KEY_ADDRESS = "server_address"
        const val KEY_LEGACY = "legacy_done"
    }
}
