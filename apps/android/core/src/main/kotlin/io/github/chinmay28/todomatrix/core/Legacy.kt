package io.github.chinmay28.todomatrix.core

/**
 * The tasks of the app's earlier versions, which were the web app inside the
 * APK, keeping its tasks in the web view's localStorage under
 * `todo-matrix/v1` ([Store.LEGACY_KEY]) on the origin those versions served
 * themselves from, [ORIGIN].
 *
 * localStorage is per origin, and nothing but a page on that origin can read
 * it. So, once, the app loads a blank page there in a web view nobody sees
 * ([PAGE], answered by the app itself — no network), runs [READ] in it, and
 * hands what comes back to [decode]. The old storage is left as it was:
 * reading it is all this does, and a retry after a failure is safe because
 * [TaskBook.adopt] never overwrites a task the phone already holds.
 */
object Legacy {
    const val HOST = "appassets.androidplatform.net"
    const val ORIGIN = "https://$HOST"
    const val PAGE_URL = "$ORIGIN/migrate.html"

    /** The whole page: there is nothing to show; the script is run from outside. */
    const val PAGE = "<!doctype html><meta charset=\"utf-8\"><title>To Do Matrix</title>"

    /** Evaluated in that page; its result comes back JSON-encoded. */
    const val READ =
        "(function(){try{var v=window.localStorage.getItem('${Store.LEGACY_KEY}');" +
            "return v===null?{none:true}:{raw:v}}catch(e){return {error:String(e)}}})()"

    sealed class Found {
        /** No earlier version ever stored anything here: nothing to bring across. */
        data object Nothing : Found()

        /** The old blob, read as the web app would read it. */
        data class Tasks(val tasks: List<Task>) : Found()

        /** The read did not work this time (no answer, an error): try again next launch. */
        data class Failed(val why: String) : Found()
    }

    /** What `evaluateJavascript(READ)` answered (null: it never answered). */
    fun decode(result: String?): Found {
        if (result == null) return Found.Failed("no answer")
        val v = try {
            Json.parse(result)
        } catch (e: Json.ParseException) {
            return Found.Failed("unreadable answer")
        }
        if (v !is Map<*, *>) return Found.Failed("unexpected answer")
        return when {
            v["none"] == true -> Found.Nothing
            v["raw"] is String -> Found.Tasks(Store.loadBlob(v["raw"] as String).tasks)
            else -> Found.Failed(v["error"] as? String ?: "unexpected answer")
        }
    }

    /** The outcome of one attempt: the new mode state, and how many tasks came across. */
    data class Outcome(val state: ModeState, val adopted: Int)

    /**
     * Applies what was [found]. A person who used the earlier version and
     * has not answered the first screen yet is put straight into the phone
     * mode, which is where their tasks now are — the app carries on as it
     * did. A failure changes nothing, so the next launch tries again.
     */
    fun apply(state: ModeState, found: Found, book: TaskBook): Outcome = when (found) {
        is Found.Failed -> Outcome(state, 0)
        Found.Nothing -> Outcome(state.copy(legacyDone = true), 0)
        is Found.Tasks -> {
            val n = book.adopt(found.tasks)
            val mode = if (state.mode == null && found.tasks.isNotEmpty()) AppMode.PHONE else state.mode
            Outcome(state.copy(legacyDone = true, mode = mode), n)
        }
    }
}
