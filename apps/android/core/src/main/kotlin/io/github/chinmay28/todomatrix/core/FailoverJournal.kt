package io.github.chinmay28.todomatrix.core

enum class FailoverKind(val id: String) {
    /** Switched from one server to another by itself. */
    FAILOVER("failover"),

    /** No server in the list answered. */
    NONE_REACHABLE("none-reachable");

    companion object {
        fun of(id: String?): FailoverKind? = entries.firstOrNull { it.id == id }
    }
}

/**
 * One automatic move, as the journal keeps it: when ([at], epoch ms), what
 * kind, from which server, to which (none for [FailoverKind.NONE_REACHABLE]),
 * and why [from] was declared unreachable. [sync] marks a move of the phone
 * mode's sync rather than of the server mode's page.
 */
data class FailoverEvent(
    val at: Long,
    val kind: FailoverKind,
    val from: ServerEntry,
    val to: ServerEntry?,
    val reason: String,
    val sync: Boolean = false,
) {
    /** The one line the in-app notice and the notification say. */
    val notice: String
        get() {
            val subject = if (sync) "Sync couldn't reach" else "Couldn't reach"
            return when (kind) {
                FailoverKind.FAILOVER -> "$subject ${from.label} — switched to ${to?.label ?: "another server"}"
                FailoverKind.NONE_REACHABLE -> "$subject ${from.label} or any other server in the list"
            }
        }

    /** The journal's line under the time: what happened, with addresses, and why. */
    val detail: String
        get() {
            val what = when (kind) {
                FailoverKind.FAILOVER -> "${from.description} → ${to?.description ?: "?"}"
                FailoverKind.NONE_REACHABLE -> "${from.description} → none reachable"
            }
            return (if (sync) "Sync: " else "") + "$what. Why: $reason."
        }
}

/**
 * The last [CAPACITY] failover events, newest first — kept in the app's
 * preferences as JSON, so they outlive the process. Adding the 21st drops
 * the oldest. A stored journal that does not read is dropped, never thrown;
 * an event in it that does not read is left out.
 */
data class FailoverJournal(val events: List<FailoverEvent> = emptyList()) {
    fun add(event: FailoverEvent): FailoverJournal = FailoverJournal((listOf(event) + events).take(CAPACITY))

    fun encode(): String = Json.stringify(events.map(::encodeEvent))

    companion object {
        const val CAPACITY = 20

        fun parse(text: String?): FailoverJournal {
            if (text.isNullOrBlank()) return FailoverJournal()
            val raw = try {
                Json.parse(text)
            } catch (_: Exception) {
                // Not JSON (or not JSON this reader takes): dropped, never thrown.
                return FailoverJournal()
            } as? List<*> ?: return FailoverJournal()
            return FailoverJournal(raw.mapNotNull(::decodeEvent).sortedByDescending { it.at }.take(CAPACITY))
        }

        private fun encodeServer(e: ServerEntry): Map<String, Any?> = linkedMapOf("address" to e.address, "name" to e.name)

        private fun decodeServer(v: Any?): ServerEntry? {
            val m = v as? Map<*, *> ?: return null
            val address = m["address"] as? String ?: return null
            return ServerEntry.of(address, m["name"] as? String ?: "").getOrNull()
        }

        private fun encodeEvent(e: FailoverEvent): Map<String, Any?> = linkedMapOf<String, Any?>(
            "at" to e.at,
            "kind" to e.kind.id,
            "from" to encodeServer(e.from),
        ).apply {
            e.to?.let { put("to", encodeServer(it)) }
            put("reason", e.reason)
            if (e.sync) put("via", "sync")
        }

        private fun decodeEvent(v: Any?): FailoverEvent? {
            val m = v as? Map<*, *> ?: return null
            val at = (m["at"] as? Double)?.takeIf { it >= 0 && it == Math.floor(it) }?.toLong() ?: return null
            val kind = FailoverKind.of(m["kind"] as? String) ?: return null
            val from = decodeServer(m["from"]) ?: return null
            val to = if (m.containsKey("to")) decodeServer(m["to"]) ?: return null else null
            if (kind == FailoverKind.FAILOVER && to == null) return null
            val reason = m["reason"] as? String ?: return null
            return FailoverEvent(at, kind, from, if (kind == FailoverKind.FAILOVER) to else null, reason, m["via"] == "sync")
        }
    }
}
