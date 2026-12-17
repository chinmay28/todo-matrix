package io.github.chinmay28.todomatrix.core

/**
 * The two ways the app runs — SAND Vault's first-screen choice.
 *
 * - [SERVER]: a self-hosted To Do Matrix (scripts/serve.mjs) in an
 *   origin-locked web view. That page keeps its tasks in the web view's own
 *   storage for that address, on this phone, and syncs them with the server
 *   when that is turned on in the page's menu.
 * - [PHONE]: the native app, its tasks in a file on this phone ([TaskBook]),
 *   synced with a server when that is turned on in its menu ([PhoneSync]).
 *
 * Each keeps its own data. Switching never moves, merges or deletes either;
 * the two hold the same tasks only when both sync with the same server.
 */
enum class AppMode(val id: String) {
    SERVER("server"),
    PHONE("phone");

    val other: AppMode get() = if (this == SERVER) PHONE else SERVER

    companion object {
        fun of(id: String?): AppMode? = entries.firstOrNull { it.id == id }
    }
}

/**
 * What the app remembers about its mode: which one (null until the first
 * screen is answered), the servers of "Connect to a server" and which one is
 * in use ([ServerList]; kept while the phone mode is in use, so switching
 * back is one tap), and whether an earlier version's tasks have been brought
 * across yet ([Legacy]).
 */
data class ModeState(
    val mode: AppMode? = null,
    val servers: ServerList = ServerList(),
    val legacyDone: Boolean = false,
) {
    /** The server in use, if there is one. */
    val server: ServerOrigin? get() = servers.active?.origin

    /** Its address ("http://pi.local:8688"), or "" — what the phone mode's sync offers to sync with. */
    val serverAddress: String get() = servers.active?.address ?: ""
}

/** What the app shows. */
sealed class Screen {
    /**
     * The first screen. [preselect] is the card already chosen; [returnTo]
     * is the mode Back goes back to, unchanged — null on a first launch,
     * where Back leaves the app.
     */
    data class Setup(val preselect: AppMode?, val returnTo: AppMode?) : Screen()

    data class Server(val origin: ServerOrigin) : Screen()

    data object Phone : Screen()

    /**
     * The list of servers ("Servers…"), from either mode or from Settings;
     * Back returns to Settings when it came from there ([fromSettings]),
     * otherwise to the mode in use.
     */
    data class Servers(val fromSettings: Boolean = false) : Screen()

    /** The failover journal ("Failover history"); Back returns to [back]. */
    data class History(val back: Screen) : Screen()

    /**
     * The app's own Settings: where the tasks are (the mode, the server in
     * use, the one-tap switch), Servers…, Failover history, About. Reached
     * from the phone mode's ⋯ sheet, the launcher's *Settings* shortcut, a
     * server's page (its ⋯ → App settings, through the bridge) or the small
     * button over a page that offers no such entry. Back returns to the mode
     * in use.
     */
    data object Settings : Screen()
}

/** A change of mode: what to remember, and what to show. */
data class Switch(val state: ModeState, val screen: Screen)

/**
 * Every decision about modes: what a launch shows, what the one-tap switch
 * does (including when no server has been set yet), and what the mode
 * badge and the switch say. ModesTest holds the cases.
 */
object Modes {
    /** What a launch shows. */
    fun screen(state: ModeState): Screen = when (state.mode) {
        null -> Screen.Setup(preselect = null, returnTo = null)
        AppMode.PHONE -> Screen.Phone
        AppMode.SERVER -> state.server?.let { Screen.Server(it) } ?: Screen.Setup(AppMode.SERVER, returnTo = null)
    }

    /**
     * Switch to [target]. Instant and lossless: only the remembered mode
     * changes. A server mode with no server yet asks for the address first,
     * leaving the state alone until one is given — Back from there returns to
     * the current mode exactly as it was.
     */
    fun switchTo(state: ModeState, target: AppMode): Switch = when (target) {
        AppMode.PHONE -> Switch(state.copy(mode = AppMode.PHONE), Screen.Phone)
        AppMode.SERVER -> state.server?.let { Switch(state.copy(mode = AppMode.SERVER), Screen.Server(it)) }
            ?: Switch(state, Screen.Setup(AppMode.SERVER, returnTo = state.mode))
    }

    /** The first screen's Continue with the server card chosen and [address] typed. */
    fun connect(state: ModeState, address: String): Result<Switch> = state.servers.connect(address).map { list ->
        Switch(state.copy(mode = AppMode.SERVER, servers = list), Screen.Server(list.active!!.origin))
    }

    /**
     * "Use" on a server in the list: it becomes the one in use and the
     * server mode shows it. A manual switch, not a failover.
     */
    fun use(state: ModeState, index: Int): Switch? {
        val list = state.servers.use(index)
        val entry = list.entries.getOrNull(index) ?: return null
        return Switch(state.copy(mode = AppMode.SERVER, servers = list), Screen.Server(entry.origin))
    }

    /**
     * A failover moved to [index]: only the server in use changes (the list
     * keeps its order), and its start page shows.
     */
    fun failover(state: ModeState, index: Int): Switch? = use(state, index)

    /** The list was edited on the Servers screen; nothing else changes. */
    fun edit(state: ModeState, servers: ServerList): ModeState = state.copy(servers = servers)

    /**
     * Removes a server. While the server mode is in use the last one stays —
     * the way out is the phone mode, as when no server is set.
     */
    fun remove(state: ModeState, index: Int): Result<ModeState> =
        state.servers.remove(index, keepOne = state.mode == AppMode.SERVER).map { state.copy(servers = it) }

    /** Back on the first screen: where it returns to, or null to leave the app. */
    fun back(state: ModeState, setup: Screen.Setup): Screen? = setup.returnTo?.let { screen(state.copy(mode = it)) }

    /** Back from the Servers screen: the mode in use, showing the server now in use. */
    fun back(state: ModeState): Screen = screen(state)

    /**
     * Back from a screen reached from somewhere else: Servers… to Settings
     * when it was opened there, History to the Servers screen or Settings it
     * was opened from; anything else to the mode in use (showing the server
     * now in use, which a Use or a failover may have changed).
     */
    fun backFrom(state: ModeState, from: Screen): Screen = when (from) {
        is Screen.Servers -> if (from.fromSettings) Screen.Settings else screen(state)
        is Screen.History -> when (val b = from.back) {
            is Screen.Servers, Screen.Settings -> b
            else -> screen(state)
        }
        else -> screen(state)
    }

    /**
     * "Servers…": the list — unless no server has been given yet and the
     * server mode is not in use, when the first screen asks for one (Back
     * returning to the mode in use).
     */
    fun servers(state: ModeState, fromSettings: Boolean = false): Screen =
        if (state.servers.isEmpty() && state.mode != AppMode.SERVER) {
            Screen.Setup(AppMode.SERVER, returnTo = state.mode)
        } else {
            Screen.Servers(fromSettings)
        }

    /**
     * Where "Settings" goes (the launcher shortcut, a page, the phone's ⋯):
     * Settings — or, before the first screen has been answered, the first
     * screen, which is where there is something to decide.
     */
    fun settings(state: ModeState): Screen =
        if (state.mode == null) Screen.Setup(preselect = null, returnTo = null) else Screen.Settings

    /**
     * Whether the app draws its own small Settings button over a server's
     * page. The strip that used to sit above the page was the way into the
     * app's settings there; now a page offers it in its own menu and says so
     * through the bridge ([BridgeRequest.SettingsShown]). A page from an
     * older server never says so, and then — once it has finished loading,
     * so a page about to announce itself does not flash the button — the app
     * shows its own. Never while the cannot-reach screen covers the page
     * ([errorShown]): that screen has its own Settings button.
     */
    fun settingsFallback(pageLoaded: Boolean, pageAnnounced: Boolean, errorShown: Boolean = false): Boolean =
        pageLoaded && !pageAnnounced && !errorShown

    /**
     * The Settings screen's line that says where the tasks are: the phone,
     * or the server in use (its name or address).
     */
    fun where(state: ModeState): String = when (state.mode) {
        AppMode.PHONE -> "On this phone"
        AppMode.SERVER -> state.servers.active?.let { "Connected to ${it.description}" } ?: "Connect to a server"
        null -> "Not chosen yet"
    }

    /** The badge that always says which mode is showing. */
    fun badge(state: ModeState, mode: AppMode): String = when (mode) {
        AppMode.PHONE -> "On this phone"
        AppMode.SERVER -> state.servers.active?.label ?: "Server"
    }

    /** The one-tap switch's label, from [mode]. */
    fun switchLabel(state: ModeState, mode: AppMode): String = when (mode.other) {
        AppMode.PHONE -> "Use this phone"
        AppMode.SERVER -> state.servers.active?.let { "Use the server (${it.label})" } ?: "Use a server…"
    }

    /** The launcher shortcut's short label (launchers cut long ones). */
    fun shortcutLabel(mode: AppMode): String = if (mode.other == AppMode.PHONE) "Switch to phone" else "Switch to server"
}
