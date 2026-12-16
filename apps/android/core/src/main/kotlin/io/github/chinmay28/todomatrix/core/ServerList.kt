package io.github.chinmay28.todomatrix.core

/**
 * One server of "Connect to a server": where it is ([origin], read exactly
 * as the first screen reads an address — [ServerOrigin.parse]) and,
 * optionally, what the person calls it.
 */
data class ServerEntry(val origin: ServerOrigin, val name: String = "") {
    /** The address as it is stored and compared: "http://pi.local:8688". */
    val address: String get() = origin.toString()

    /** What the screens call it: its name, or its host and port. */
    val label: String get() = name.trim().ifEmpty { origin.label }

    /** Its name and where it is — "Home Pi (pi.local:8688)", or just "pi.local:8688" — for the notice and the journal. */
    val description: String get() = if (name.isBlank()) origin.label else "${name.trim()} (${origin.label})"

    companion object {
        /** An entry from what was typed, or why not. */
        fun of(address: String, name: String = ""): Result<ServerEntry> =
            ServerOrigin.parse(address).map { ServerEntry(it, name.trim()) }
    }
}

/**
 * The servers of "Connect to a server", in the order failover tries them,
 * and which one is in use ([active]). Every change returns a new list; the
 * ones that can be refused return a [Result] whose failure says why, in
 * words for the screen. The active entry is followed through moves and
 * removals: reordering never changes which server is showing.
 *
 * Kept in the app's preferences as JSON ([encode]); a phone that had one
 * address before this list existed starts with it as the only entry
 * ([migrate]).
 */
data class ServerList(val entries: List<ServerEntry> = emptyList(), val activeIndex: Int = 0) {
    init {
        require(if (entries.isEmpty()) activeIndex == 0 else activeIndex in entries.indices) { "active index out of range" }
    }

    /** The server in use; null while the list is empty. */
    val active: ServerEntry? get() = entries.getOrNull(activeIndex)

    val size: Int get() = entries.size

    fun isEmpty(): Boolean = entries.isEmpty()

    fun indexOf(origin: ServerOrigin): Int = entries.indexOfFirst { it.origin == origin }

    /** Adds a server at the end. The first one added becomes the one in use. */
    fun add(address: String, name: String = ""): Result<ServerList> = ServerEntry.of(address, name).mapCatching { e ->
        if (indexOf(e.origin) >= 0) throw IllegalArgumentException(DUPLICATE)
        copy(entries = entries + e)
    }

    /** Changes a server's address or name, in place. Another entry's address is refused. */
    fun edit(index: Int, address: String, name: String): Result<ServerList> {
        if (index !in entries.indices) return Result.failure(IllegalArgumentException("There is no such server."))
        return ServerEntry.of(address, name).mapCatching { e ->
            val at = indexOf(e.origin)
            if (at >= 0 && at != index) throw IllegalArgumentException(DUPLICATE)
            copy(entries = entries.toMutableList().also { it[index] = e })
        }
    }

    /**
     * Removes a server. With [keepOne] (the server mode is in use) the last
     * one cannot go: the way out is to switch to the phone first. Removing
     * the one in use makes the next one (or else the one before) the one in
     * use.
     */
    fun remove(index: Int, keepOne: Boolean): Result<ServerList> {
        if (index !in entries.indices) return Result.failure(IllegalArgumentException("There is no such server."))
        if (keepOne && entries.size == 1) return Result.failure(IllegalArgumentException(LAST))
        val rest = entries.filterIndexed { i, _ -> i != index }
        val active = when {
            rest.isEmpty() -> 0
            index < activeIndex -> activeIndex - 1
            index == activeIndex -> minOf(index, rest.size - 1)
            else -> activeIndex
        }
        return Result.success(ServerList(rest, active))
    }

    /** Moves a server one place up ([by] -1) or down (+1). The one in use stays in use. Past an end: unchanged. */
    fun move(index: Int, by: Int): ServerList {
        val to = index + by
        if (index !in entries.indices || to !in entries.indices || by == 0) return this
        val list = entries.toMutableList()
        val e = list.removeAt(index)
        list.add(to, e)
        val active = when (activeIndex) {
            index -> to
            in minOf(index, to)..maxOf(index, to) -> activeIndex - Integer.signum(by)
            else -> activeIndex
        }
        return ServerList(list, active)
    }

    /** Makes [index] the server in use. */
    fun use(index: Int): ServerList = if (index in entries.indices) copy(activeIndex = index) else this

    /**
     * The first screen's Continue: the server typed becomes the one in use —
     * the entry already in the list for it, or a new one at the end.
     */
    fun connect(address: String): Result<ServerList> = ServerOrigin.parse(address).map { o ->
        val at = indexOf(o)
        if (at >= 0) use(at) else ServerList(entries + ServerEntry(o), entries.size)
    }

    /** The list as stored: `{"active":0,"servers":[{"address":"http://pi.local:8688","name":"Home Pi"}]}`. */
    fun encode(): String = Json.stringify(
        linkedMapOf(
            "active" to activeIndex.toDouble(),
            "servers" to entries.map { linkedMapOf("address" to it.address, "name" to it.name) },
        ),
    )

    companion object {
        const val DUPLICATE = "That server is already in the list."
        const val LAST = "This is the only server. Add another before removing it, or switch to this phone first."

        /**
         * A stored list, or null when [text] does not read as one. Entries
         * whose address no longer reads, and repeats, are left out; an
         * active index out of range falls back to the first entry.
         */
        fun decode(text: String?): ServerList? {
            if (text.isNullOrBlank()) return null
            val root = try {
                Json.parse(text)
            } catch (_: Exception) {
                // Not JSON (or not JSON this reader takes): dropped, never thrown.
                return null
            } as? Map<*, *> ?: return null
            val raw = root["servers"] as? List<*> ?: return null
            val entries = mutableListOf<ServerEntry>()
            val wanted = (root["active"] as? Double)?.toInt() ?: 0
            var active = wanted
            raw.forEachIndexed { i, item ->
                val m = item as? Map<*, *>
                val e = (m?.get("address") as? String)?.let { ServerEntry.of(it, m["name"] as? String ?: "").getOrNull() }
                if (e == null || entries.any { it.origin == e.origin }) {
                    if (i < wanted) active--
                } else {
                    entries += e
                }
            }
            return ServerList(entries, if (active in entries.indices) active else 0)
        }

        /** The list a phone starts with after the update: the one address it had (if it reads), and nothing else. */
        fun migrate(address: String): ServerList =
            if (address.isBlank()) ServerList() else ServerEntry.of(address).map { ServerList(listOf(it)) }.getOrDefault(ServerList())
    }
}
