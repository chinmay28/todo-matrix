package io.github.chinmay28.todomatrix.core

/**
 * One task, as the web app keeps it (src/types.ts `Task`). Timestamps are
 * ISO strings exactly as `Date.toISOString()` writes them ([Iso]); they are
 * compared as strings, as the web app does, which is right for that format.
 */
data class Task(
    val id: String,
    val title: String,
    val quadrant: Quadrant,
    /** Also the stable sort key within a quadrant. */
    val createdAt: String,
    val completedAt: String?,
) {
    val done: Boolean get() = completedAt != null

    /** The task as JSON, keys in the web app's order. */
    fun toJson(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "title" to title,
        "quadrant" to quadrant.id,
        "createdAt" to createdAt,
        "completedAt" to completedAt,
    )

    companion object {
        /** src/store.ts isTask: the task [value] is, or null when it is not one. */
        fun fromJson(value: Any?): Task? {
            if (value !is Map<*, *>) return null
            val id = value["id"] as? String ?: return null
            val title = value["title"] as? String ?: return null
            val quadrant = Quadrant.of(value["quadrant"] as? String) ?: return null
            val createdAt = value["createdAt"] as? String ?: return null
            // Present and null, or a string; missing is not a task.
            if (!value.containsKey("completedAt")) return null
            val completed = value["completedAt"]
            if (completed != null && completed !is String) return null
            return Task(id, title, quadrant, createdAt, completed as String?)
        }
    }
}

/** src/store.ts `State`: every task, in capture order. */
data class State(val tasks: List<Task>) {
    companion object {
        val EMPTY = State(emptyList())
    }
}

/** src/store.ts `Action`, one case each. */
sealed class Action {
    data class Add(val id: String, val title: String, val quadrant: Quadrant, val at: String) : Action()
    data class Toggle(val id: String, val at: String) : Action()
    data class Move(val id: String, val quadrant: Quadrant) : Action()
    data class Rename(val id: String, val title: String) : Action()
    data class Remove(val id: String) : Action()
    data class ClearDone(val quadrant: Quadrant) : Action()

    /** Merge tasks from a backup: same id → the backup's copy, new id → added. */
    data class Import(val tasks: List<Task>) : Action()

    /**
     * What a sync brought ([PhoneSync]): each change applies only where the
     * task is still as the sync saw it, so an edit made in the meantime is
     * never written over.
     */
    data class Sync(val changes: List<Change>) : Action()
}

/**
 * src/store.ts, ported: the reducer and the queries the screens are drawn
 * from. Same inputs, same answers — StoreTest is src/store.test.ts case for
 * case.
 */
object Store {
    /** `String.prototype.trim()`: JavaScript's whitespace, not just ASCII. */
    fun jsTrim(s: String): String = s.trim { it.isWhitespace() || it == '\uFEFF' || it == '\u00A0' }

    fun reduce(state: State, action: Action): State = when (action) {
        is Action.Add -> {
            val title = jsTrim(action.title)
            if (title.isEmpty()) state else State(state.tasks + Task(action.id, title, action.quadrant, action.at, null))
        }
        is Action.Toggle -> map(state, action.id) { it.copy(completedAt = if (it.completedAt == null) action.at else null) }
        is Action.Move -> map(state, action.id) { it.copy(quadrant = action.quadrant) }
        is Action.Rename -> {
            val title = jsTrim(action.title)
            if (title.isEmpty()) state else map(state, action.id) { it.copy(title = title) }
        }
        is Action.Remove -> State(state.tasks.filter { it.id != action.id })
        is Action.ClearDone -> State(state.tasks.filter { it.quadrant != action.quadrant || it.completedAt == null })
        is Action.Import -> {
            // A merge, never a replace: importing can't lose a task this
            // device already holds. Existing tasks keep their place, new ones
            // follow. A backup naming one id twice: the later row wins, at
            // the earlier row's place (a JavaScript Map's set()).
            val incoming = LinkedHashMap<String, Task>()
            for (t in action.tasks) incoming[t.id] = t
            val known = state.tasks.mapTo(HashSet()) { it.id }
            State(state.tasks.map { incoming[it.id] ?: it } + incoming.values.filter { it.id !in known })
        }
        is Action.Sync -> if (action.changes.isEmpty()) state else State(io.github.chinmay28.todomatrix.core.Sync.applyChanges(state.tasks, action.changes))
    }

    private fun map(state: State, id: String, fn: (Task) -> Task) = State(state.tasks.map { if (it.id == id) fn(it) else it })

    /** Open tasks of a quadrant, oldest first — the order they were captured in. */
    fun openTasks(state: State, q: Quadrant): List<Task> = state.tasks.filter { it.quadrant == q && it.completedAt == null }

    /** Completed tasks of a quadrant, most recently finished first. */
    fun doneTasks(state: State, q: Quadrant): List<Task> =
        state.tasks.filter { it.quadrant == q && it.completedAt != null }.sortedWith { a, b -> b.completedAt!!.compareTo(a.completedAt!!) }

    /** The open-task count of every quadrant — what the matrix cards and the widget show. */
    fun openCounts(state: State): Counts = Counts(
        Quadrant.entries.associateWith { q -> state.tasks.count { it.quadrant == q && it.completedAt == null } },
    )

    // -----------------------------------------------------------------------
    // src/store.ts load/save: the `{ "tasks": [...] }` blob the web app keeps
    // under localStorage `todo-matrix/v1`. The phone app reads it once, to
    // bring an earlier version's tasks across (LegacyStore).

    const val LEGACY_KEY = "todo-matrix/v1"

    /** src/store.ts load: defensive — anything that isn't valid tasks is dropped, never thrown. */
    fun loadBlob(raw: String?): State {
        if (raw == null) return State.EMPTY
        val parsed = try {
            Json.parse(raw)
        } catch (_: Json.ParseException) {
            return State.EMPTY
        }
        if (parsed !is Map<*, *>) return State.EMPTY
        val tasks = parsed["tasks"] as? List<*> ?: return State.EMPTY
        return State(tasks.mapNotNull(Task::fromJson))
    }

    /** src/store.ts save: `JSON.stringify({ tasks })`. */
    fun saveBlob(state: State): String = Json.stringify(mapOf("tasks" to state.tasks.map(Task::toJson)))
}
