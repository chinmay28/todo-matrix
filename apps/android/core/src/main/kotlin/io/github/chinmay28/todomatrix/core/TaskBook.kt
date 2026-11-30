package io.github.chinmay28.todomatrix.core

import java.time.Instant

/**
 * Where the phone app's tasks are kept: one file's text. The app's
 * implementation is a private file written atomically; tests use memory.
 */
interface TaskFile {
    /** The file's text, or null when there is none yet. */
    fun read(): String?

    /** Replace the file's text, all or nothing. */
    fun write(text: String)

    /** Keep an unreadable file aside, never overwrite it. */
    fun quarantine()
}

/**
 * The phone app's tasks: the [Store] reducer over a [TaskFile].
 *
 * The file is a backup file — the same JSON the web app's ⋯ → Export tasks
 * writes ([Backup]), rewritten after every change — so the phone's own store
 * is always a valid backup, readable by the web app as it is. A file that
 * does not read as one is set aside ([TaskFile.quarantine]) rather than
 * written over, so a damaged store can still be recovered by hand; the app
 * then starts empty.
 *
 * Thread-safe: every change is one synchronized reduce-and-write.
 */
class TaskBook(private val file: TaskFile, private val clock: () -> Instant = Instant::now) {
    /** What a load found: how many unreadable rows were dropped, and whether the whole file was set aside. */
    var loadSkipped = 0
        private set
    var quarantined = false
        private set

    // After the two above: load() sets them, and initializers run in order.
    @Volatile
    var state: State = load()
        private set

    private val listeners = mutableListOf<(State) -> Unit>()

    private fun load(): State {
        val text = file.read() ?: return State.EMPTY
        return when (val r = Backup.fromBackup(text.removePrefix("\uFEFF"))) {
            is Backup.Result.Ok -> {
                loadSkipped = r.skipped
                State(r.tasks)
            }
            is Backup.Result.Error -> {
                file.quarantine()
                quarantined = true
                State.EMPTY
            }
        }
    }

    fun now(): String = Iso.of(clock())

    /** Apply [action]; the file is written before listeners hear of it. A no-op change writes nothing. */
    fun dispatch(action: Action): State {
        val next: State
        val heard: List<(State) -> Unit>
        synchronized(this) {
            val prev = state
            next = Store.reduce(prev, action)
            if (next == prev) return prev
            file.write(Backup.toBackup(next.tasks, clock()))
            state = next
            heard = listeners.toList()
        }
        heard.forEach { it(next) }
        return next
    }

    fun add(title: String, quadrant: Quadrant) = dispatch(Action.Add(Ids.next(), title, quadrant, now()))

    fun toggle(id: String) = dispatch(Action.Toggle(id, now()))

    /** The backup the ⋯ menu exports: every task, completed ones included. */
    fun export(at: Instant = clock()): String = Backup.toBackup(state.tasks, at)

    /**
     * Tasks from an earlier version's store, taken only where this book does
     * not hold the id yet — so running it twice, or after the person has
     * started using the phone app, can never overwrite anything.
     */
    fun adopt(tasks: List<Task>): Int {
        val known = state.tasks.mapTo(HashSet()) { it.id }
        val fresh = tasks.filter { it.id !in known }.distinctBy { it.id }
        if (fresh.isNotEmpty()) dispatch(Action.Import(fresh))
        return fresh.size
    }

    fun listen(l: (State) -> Unit): () -> Unit {
        synchronized(this) { listeners += l }
        return { synchronized(this) { listeners -= l } }
    }
}
