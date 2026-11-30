package io.github.chinmay28.todomatrix.core

/**
 * The four Eisenhower quadrants, as the web app defines them (src/types.ts),
 * in its grid order: urgent on the left, important on top — Do, Schedule,
 * Delegate, Later. The ids are the contract: they are what a backup file and
 * the #add launch hash carry. QuadrantTest reads src/types.ts to keep the two
 * in step, names and hints included.
 */
enum class Quadrant(
    val id: String,
    val label: String,
    /** The one-line answer to "what do I do with tasks here?" */
    val hint: String,
    val important: Boolean,
    val urgent: Boolean,
) {
    DO("do", "Do", "Do it now", important = true, urgent = true),
    SCHEDULE("schedule", "Schedule", "Decide when", important = true, urgent = false),
    DELEGATE("delegate", "Delegate", "Hand it off", important = false, urgent = true),
    LATER("later", "Later", "Drop or defer", important = false, urgent = false);

    /** The focus view's subtitle: "Important · not urgent — decide when". */
    val describe: String
        get() = "${if (important) "Important" else "Not important"} · ${if (urgent) "urgent" else "not urgent"} — ${hint.lowercase()}"

    companion object {
        fun of(id: String?): Quadrant? = entries.firstOrNull { it.id == id }

        /** src/types.ts quadrantFor: the two answers → the quadrant. */
        fun forAnswers(important: Boolean, urgent: Boolean): Quadrant =
            if (important) (if (urgent) DO else SCHEDULE) else (if (urgent) DELEGATE else LATER)
    }
}
