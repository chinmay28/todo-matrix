package io.github.chinmay28.todomatrix.core

/** Why an exchange did not happen (src/sync/words.ts `SyncFailure`). */
enum class SyncFailure(val id: String) {
    UNREACHABLE("unreachable"),
    UNSUPPORTED("unsupported"),
    FORMAT("format"),
    REFUSED("refused"),
    FAILED("failed");

    companion object {
        fun of(id: String?): SyncFailure? = entries.firstOrNull { it.id == id }
    }
}

/**
 * What syncing says on screen — src/sync/words.ts, word for word, so the
 * phone mode and the web app ask the same question the same way. The cases
 * under "words" in sync-cases.json are run by both suites (SyncCasesTest).
 * `device` is what this instance calls itself: "phone" here, "device" in a
 * browser.
 */
object SyncWords {
    const val DEVICE = "phone"

    /** The notice on the matrix while a conflict waits. */
    fun noticeText(count: Int, device: String = DEVICE): String =
        if (count == 1) {
            "A task was changed on this $device and on another while they were apart. Choose which to keep ›"
        } else {
            "$count tasks were changed on this $device and on another while they were apart. Choose which to keep ›"
        }

    /** What happened to one task, over its versions (null: deleted; the first is this instance's). */
    fun conflictWhat(versions: List<Task?>, device: String = DEVICE): String {
        val here = if (versions.firstOrNull() == null) "Deleted" else "Changed"
        val there = if (versions.drop(1).all { it == null }) "deleted" else "changed"
        return "$here on this $device, and $there on another before the two were next in touch. Nothing has been overwritten."
    }

    /** Above each version: whose it is. */
    fun versionLabel(index: Int, device: String = DEVICE): String = if (index == 0) "On this $device" else "On another"

    /** A version's first line: its title, or that it is a deletion. */
    fun versionTitle(task: Task?): String = task?.title ?: "Deleted"

    /** A version's second line: "Schedule · not done". Nothing for a deletion. */
    fun versionDetail(task: Task?): String =
        if (task == null) "" else "${task.quadrant.label} · ${if (task.completedAt == null) "not done" else "done"}"

    /** The button under a version. */
    fun keepLabel(task: Task?): String = if (task == null) "Keep it deleted" else "Keep this one"

    /** The backup note's first sentence: where the tasks are. */
    fun whereText(server: String?, device: String = DEVICE): String =
        if (server == null) "Your tasks are kept only on this $device." else "Your tasks are kept on this $device and synced with $server."

    /** What turning sync on will do, said before it is turned on. */
    fun offerText(device: String = DEVICE): String =
        "Keep this $device and your others holding the same tasks, through a To Do Matrix server you host. " +
            "Each keeps working by itself when it cannot reach the server, and catches up when it can."

    /** How the last exchange went. [agoMs] is how long ago it worked; null when it has not yet. */
    fun statusText(agoMs: Long?, syncing: Boolean): String {
        if (syncing) return "Syncing…"
        if (agoMs == null) return "Not synced yet."
        val minutes = Math.floorDiv(agoMs, 60_000L)
        if (minutes < 1) return "Synced just now."
        if (minutes < 60) return "Synced $minutes min ago."
        val hours = minutes / 60
        if (hours < 48) return "Synced $hours h ago."
        return "Synced ${hours / 24} days ago."
    }

    /** Why an exchange failed. */
    fun failureWhy(failure: SyncFailure, server: String): String = when (failure) {
        SyncFailure.UNREACHABLE -> "$server cannot be reached."
        SyncFailure.UNSUPPORTED -> "$server does not sync: it is not a To Do Matrix server, or is an older one."
        SyncFailure.FORMAT -> "$server runs a different version of To Do Matrix and cannot sync with this one; update both."
        SyncFailure.REFUSED -> "$server does not take sync from this address (its TODOMATRIX_SYNC_ORIGINS decides)."
        SyncFailure.FAILED -> "$server could not sync just now."
    }

    /** Why the last exchange failed, and that nothing is lost by it. */
    fun failureText(failure: SyncFailure, server: String, device: String = DEVICE): String =
        "${failureWhy(failure, server)} Your changes are kept on this $device and sync when it works again."
}
