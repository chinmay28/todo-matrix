package io.github.chinmay28.todomatrix.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

/** Timestamps as `Date.prototype.toISOString()` writes them: UTC, milliseconds, `Z`. */
object Iso {
    private val format = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    fun of(at: Instant): String = format.format(at)
}

/** src/store.ts newId: `crypto.randomUUID()`, the same shape. */
object Ids {
    fun next(): String = UUID.randomUUID().toString()
}

/**
 * src/backup.ts, ported: the backup is the task list as a JSON file the
 * person keeps — the web app's ⋯ menu writes it, and the phone app writes
 * exactly the same bytes for the same tasks and moment, so a file moves
 * tasks between the phone, any browser and back.
 *
 *   { "app": "todo-matrix", "format": 1, "exportedAt": "…", "tasks": [Task…] }
 *
 * `format` is the backup's own version; a later format must keep reading
 * this one. Import also accepts the bare `{ "tasks": [...] }` localStorage
 * blob. BackupTest is src/backup.test.ts case for case.
 */
object Backup {
    const val FORMAT = 1

    /** `JSON.stringify({ app, format, exportedAt, tasks }, null, 2)` and a newline. */
    fun toBackup(tasks: List<Task>, at: Instant): String = Json.stringify(
        linkedMapOf(
            "app" to "todo-matrix",
            "format" to FORMAT,
            "exportedAt" to Iso.of(at),
            "tasks" to tasks.map(Task::toJson),
        ),
        indent = 2,
    ) + "\n"

    /** todo-matrix-2026-11-16.json — the date the person made it, in their own day. */
    fun fileName(day: LocalDate): String = "todo-matrix-%04d-%02d-%02d.json".format(day.year, day.monthValue, day.dayOfMonth)

    sealed class Result {
        data class Ok(val tasks: List<Task>, val skipped: Int) : Result()
        data class Error(val error: String) : Result()
    }

    /**
     * The tasks in a backup. Strict about the envelope (a file that isn't one
     * is an error the person sees), lenient about rows: a malformed task is
     * skipped and counted. The messages are the web app's.
     */
    fun fromBackup(text: String): Result {
        val parsed = try {
            Json.parse(text)
        } catch (_: Json.ParseException) {
            return Result.Error("That file is not a To Do Matrix backup (not JSON).")
        }
        if (parsed !is Map<*, *>) return Result.Error("That file is not a To Do Matrix backup.")
        if (parsed.containsKey("app") && parsed["app"] != "todo-matrix") {
            return Result.Error("That file is a backup from another app.")
        }
        val format = parsed["format"]
        if (format is Double && format > FORMAT) {
            return Result.Error("That backup is from a newer version of To Do Matrix — update this one first.")
        }
        val rows = parsed["tasks"] as? List<*> ?: return Result.Error("That file is not a To Do Matrix backup (no task list).")
        val tasks = rows.mapNotNull(Task::fromJson)
        return Result.Ok(tasks, rows.size - tasks.size)
    }

    /** "Imported 3 tasks (1 unreadable, skipped)." — the web menu's message. */
    fun importedMessage(r: Result.Ok): String {
        val skipped = if (r.skipped > 0) " (${r.skipped} unreadable, skipped)" else ""
        return "Imported ${countLabel(r.tasks.size)}$skipped."
    }

    fun exportedMessage(n: Int): String = "Exported ${countLabel(n)}."

    fun countLabel(n: Int): String = "$n ${if (n == 1) "task" else "tasks"}"
}
