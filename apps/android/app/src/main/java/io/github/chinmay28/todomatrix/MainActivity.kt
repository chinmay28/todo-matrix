package io.github.chinmay28.todomatrix

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.ValueCallback
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.chinmay28.todomatrix.core.AppMode
import io.github.chinmay28.todomatrix.core.Backup
import io.github.chinmay28.todomatrix.core.FailoverEvent
import io.github.chinmay28.todomatrix.core.Action
import io.github.chinmay28.todomatrix.core.Launch
import io.github.chinmay28.todomatrix.core.Launches
import io.github.chinmay28.todomatrix.core.Legacy
import io.github.chinmay28.todomatrix.core.ModeState
import io.github.chinmay28.todomatrix.core.Modes
import io.github.chinmay28.todomatrix.core.Screen
import io.github.chinmay28.todomatrix.core.ServerProbe
import io.github.chinmay28.todomatrix.core.Switch
import io.github.chinmay28.todomatrix.ui.AddRequest
import io.github.chinmay28.todomatrix.ui.DevFlashOverlay
import io.github.chinmay28.todomatrix.ui.HistoryScreen
import io.github.chinmay28.todomatrix.ui.ServerListActions
import io.github.chinmay28.todomatrix.ui.ServersScreen
import io.github.chinmay28.todomatrix.ui.PhoneActions
import io.github.chinmay28.todomatrix.ui.PhoneApp
import io.github.chinmay28.todomatrix.ui.ServerScreen
import io.github.chinmay28.todomatrix.ui.SettingsActions
import io.github.chinmay28.todomatrix.ui.SettingsScreen
import io.github.chinmay28.todomatrix.ui.SetupScreen
import io.github.chinmay28.todomatrix.ui.Tm
import io.github.chinmay28.todomatrix.ui.TodoMatrixTheme
import java.io.ByteArrayInputStream
import java.io.File
import java.time.Instant
import java.time.LocalDate
import kotlin.concurrent.thread

/**
 * The app's one activity, and the one place modes are switched.
 *
 * A launch shows what [Modes.screen] says: the first screen (SAND Vault's
 * two cards) until it has been answered, then straight into the chosen mode
 * — the native phone app ([PhoneApp]) or a server's page ([ServerWeb]).
 * Either mode switches to the other in one tap (the phone's mode badge and
 * ⋯ menu, Settings, the launcher's "Switch to …" shortcut), and a switch
 * only changes which mode is remembered: each mode's data stays exactly where it is. (The two
 * come to hold the same tasks only by syncing with the same server — the
 * phone mode through [SyncRunner], the server's page by itself.)
 *
 * Launcher shortcuts, shared text and the widget's cells arrive here as
 * intents ([Launches]) and open the add sheet in the mode they name, or the
 * one in use.
 *
 * Nothing of the app's sits above a server's page: Settings ([SettingsScreen])
 * says where the tasks are and switches, reached from the phone's ⋯, the
 * page's own ⋯ → App settings (the bridge), the launcher's *Settings*, or —
 * over a page that offers no such entry — a small button of the app's own
 * ([Modes.settingsFallback]).
 *
 * "Connect to a server" is a list of servers ([ServersScreen]); while a
 * server's page is on screen and the app in front, [ServerWatch] probes it
 * and fails over to the next one that answers, announced through
 * [Failovers] (the snackbar here, the notification, the journal).
 */
class MainActivity : ComponentActivity() {
    private val app by lazy { TodoMatrixApp.of(this) }

    private var modeState by mutableStateOf(ModeState())

    /** What is showing; null while an earlier version's tasks are being brought across. */
    private var screen by mutableStateOf<Screen?>(null)
    private var addRequest by mutableStateOf<AddRequest?>(null)
    private var serverFailed by mutableStateOf<String?>(null)
    private var flash by mutableStateOf(false)
    private var seq = 0

    private var server: ServerWeb? = null
    private var started = false
    private var askNotify by mutableStateOf(false)

    private val watch by lazy {
        ServerWatch(
            ServerProbe(userAgent = "TodoMatrixApp/" + BuildConfig.VERSION_NAME),
            object : ServerWatch.Listener {
                override fun switchTo(index: Int, event: FailoverEvent) {
                    Modes.failover(modeState, index)?.let(::go)
                    app.failovers.record(event)
                }

                override fun failBack(index: Int) {
                    Modes.use(modeState, index)?.let(::go)
                }

                override fun noneReachable(event: FailoverEvent?) {
                    event?.let(app.failovers::record)
                }

                override fun recovered() {
                    server?.reload()
                }
            },
        )
    }

    // Asked for when a second server is saved: failover is possible from then on.
    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** A launch that arrived before there was a mode to show it in. */
    private var pending: Launch? = null

    /** The launcher's Settings, asked for while an earlier version's tasks were being brought across. */
    private var pendingSettings = false

    private var pendingFiles: ValueCallback<Array<Uri>>? = null
    private val pickFiles = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val cb = pendingFiles ?: return@registerForActivityResult
        pendingFiles = null
        val data = result.data
        val uris = if (result.resultCode != RESULT_OK || data == null) {
            null
        } else {
            val clip = data.clipData
            if (clip != null && clip.itemCount > 0) Array(clip.itemCount) { clip.getItemAt(it).uri } else data.data?.let { arrayOf(it) }
        }
        cb.onReceiveValue(uris)
    }

    private var importMessage: ((String) -> Unit)? = null
    private val pickBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val say = importMessage ?: return@registerForActivityResult
        importMessage = null
        if (uri != null) importFrom(uri, say)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        modeState = app.modes.load()
        // A launch that recreated the activity (a theme change) was already taken.
        val fresh = savedInstanceState == null
        if (!modeState.legacyDone) {
            val blocking = modeState.mode == null
            if (!blocking) show(Modes.screen(modeState))
            if (fresh) {
                pending = launchOf(intent)
                pendingSettings = Launches.settings(intent?.action)
            }
            LegacyReader(this) { found -> migrated(found, blocking) }.start()
        } else {
            show(Modes.screen(modeState))
            if (fresh) take(intent)
        }
        Shortcuts.update(this, modeState.mode)
        setContent { TodoMatrixTheme { Root() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        take(intent)
    }

    // The phone's own tasks sync (when that is turned on) while the app is in
    // front, whichever mode is showing.
    override fun onStart() {
        super.onStart()
        started = true
        app.sync.start()
        updateWatch()
    }

    override fun onStop() {
        started = false
        updateWatch()
        app.sync.stop()
        super.onStop()
    }

    override fun onDestroy() {
        watch.stop()
        server?.destroy()
        server = null
        super.onDestroy()
    }

    // -- modes ----------------------------------------------------------------

    private fun migrated(found: Legacy.Found, blocking: Boolean) {
        if (isDestroyed) return
        val out = Legacy.apply(app.modes.load(), found, app.tasks)
        modeState = out.state
        app.modes.save(out.state)
        if (out.adopted > 0) {
            Toast.makeText(this, getString(R.string.migrated, Backup.countLabel(out.adopted)), Toast.LENGTH_LONG).show()
        }
        if (blocking) {
            show(Modes.screen(modeState))
            Shortcuts.update(this, modeState.mode)
            pending?.let { deliver(it) }
        }
        if (pendingSettings) {
            pendingSettings = false
            openSettings()
        }
    }

    private fun go(sw: Switch) {
        modeState = sw.state
        app.modes.save(sw.state)
        Shortcuts.update(this, sw.state.mode)
        show(sw.screen)
        pending?.let { if (sw.screen !is Screen.Setup) deliver(it) }
    }

    private fun show(s: Screen) {
        if (s is Screen.Server) {
            val current = server
            if (current == null || current.origin != s.origin) {
                current?.destroy()
                serverFailed = null
                server = ServerWeb(
                    this,
                    s.origin,
                    ::pickFor,
                    { serverFailed = it },
                    ::openAbout,
                    onLoadFailed = { watch.loadFailed(it) },
                    onOpenSettings = ::openSettings,
                )
            }
            watch.follow(modeState.servers)
        }
        screen = s
        if (s is Screen.Server) server?.open(null)
        updateWatch()
    }

    /** Failover runs only while a server's page is on screen and the app is in front. */
    private fun updateWatch() {
        if (started && screen is Screen.Server) watch.start() else watch.stop()
    }

    private fun retryServer() {
        server?.reload()
        watch.retry()
    }

    /** A change made on the Servers screen: remembered at once; what shows changes only on Back or Use. */
    private fun edited(s: ModeState) {
        val before = modeState.servers.size
        modeState = s
        app.modes.save(s)
        if (before < 2 && s.servers.size >= 2 && app.failovers.needsPermission()) askNotify = true
    }

    private val serverListActions = object : ServerListActions {
        override fun add(address: String, name: String): String? =
            modeState.servers.add(address, name).fold({ edited(Modes.edit(modeState, it)); null }, { it.message })

        override fun edit(index: Int, address: String, name: String): String? =
            modeState.servers.edit(index, address, name).fold({ edited(Modes.edit(modeState, it)); null }, { it.message })

        override fun remove(index: Int): String? = Modes.remove(modeState, index).fold({ edited(it); null }, { it.message })

        override fun move(index: Int, by: Int) = edited(Modes.edit(modeState, modeState.servers.move(index, by)))

        override fun use(index: Int) {
            Modes.use(modeState, index)?.let(::go)
        }

        override fun usePhone() = go(Modes.switchTo(modeState, AppMode.PHONE))

        override fun history() = show(Screen.History(back = screen as? Screen.Servers ?: Screen.Servers()))

        override fun back() = show(Modes.backFrom(modeState, screen ?: Screen.Servers()))
    }

    private val settingsActions = object : SettingsActions {
        override val where: String get() = Modes.where(modeState)
        override val serverAddress: String? get() = if (modeState.mode == AppMode.SERVER) modeState.serverAddress.ifEmpty { null } else null
        override val switchLabel: String get() = modeState.mode?.let { Modes.switchLabel(modeState, it) } ?: ""
        override val noneReachable: Boolean get() = modeState.mode == AppMode.SERVER && watch.noneReachable && modeState.servers.size >= 2
        override val historyCount: Int get() = app.failovers.journal.events.size
        override val version: String get() = BuildConfig.VERSION_NAME

        override fun switchMode() = this@MainActivity.switchMode()

        override fun servers() = show(Modes.servers(modeState, fromSettings = true))

        override fun history() = show(Screen.History(back = Screen.Settings))

        override fun reload() {
            show(Modes.screen(modeState))
            retryServer()
        }

        override fun about() = openAbout()

        override fun back() = show(Modes.backFrom(modeState, Screen.Settings))
    }

    /** The app's Settings: from the phone's ⋯, a server's page, the button over an older one, the launcher. */
    private fun openSettings() {
        if (screen == null) {
            // Still bringing an earlier version's tasks across.
            pendingSettings = true
            return
        }
        show(Modes.settings(modeState))
    }

    private fun openHistory() {
        val from = screen ?: return
        if (from !is Screen.History) show(Screen.History(back = from))
    }

    private fun switchMode() {
        val mode = modeState.mode ?: return
        go(Modes.switchTo(modeState, mode.other))
    }

    /** "Servers…": the list, from either mode. With none yet on the phone, the first screen asks for one, as before. */
    private fun changeServer() {
        show(Modes.servers(modeState))
    }

    // -- launches -------------------------------------------------------------

    private fun launchOf(intent: Intent?): Launch? = intent?.let {
        Launches.from(
            it.action,
            it.type,
            it.getStringExtra(Launches.EXTRA_QUADRANT),
            it.getStringExtra(Intent.EXTRA_SUBJECT),
            it.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
        )
    }

    private fun take(intent: Intent?) {
        if (intent == null) return
        if (Launches.settings(intent.action)) {
            openSettings()
            return
        }
        val target = Launches.mode(intent.action, intent.getStringExtra(Launches.EXTRA_MODE))
        val launch = launchOf(intent)
        if (screen == null) {
            // Still bringing an earlier version's tasks across.
            pending = launch ?: pending
            return
        }
        if (target != null && target != modeState.mode) {
            pending = launch
            go(Modes.switchTo(modeState, target))
            return
        }
        launch?.let(::deliver)
    }

    private fun deliver(launch: Launch) {
        when (screen) {
            Screen.Phone -> {
                pending = null
                addRequest = AddRequest(launch, ++seq)
            }
            is Screen.Server -> {
                pending = null
                server?.open(launch)
            }
            // On the first screen: kept until a mode is chosen.
            else -> pending = launch
        }
    }

    // -- the phone mode's actions ---------------------------------------------

    private val phoneActions = object : PhoneActions {
        override val version: String get() = BuildConfig.VERSION_NAME
        override val badge: String get() = Modes.badge(modeState, AppMode.PHONE)
        override val switchLabel: String get() = Modes.switchLabel(modeState, AppMode.PHONE)
        override fun switchMode() = this@MainActivity.switchMode()
        override fun changeServer() = this@MainActivity.changeServer()
        override fun about() = openAbout()
        override fun settings() = openSettings()
        override fun devFlash() {
            flash = true
        }

        override fun exportTasks(onMessage: (String) -> Unit) {
            val now = Instant.now()
            val text = app.tasks.export(now)
            val n = app.tasks.state.tasks.size
            val name = Backup.fileName(LocalDate.now())
            thread(name = "export") {
                val result = runCatching { Downloads.save(this@MainActivity, ByteArrayInputStream(text.toByteArray()), name, "application/json") }
                runOnUiThread {
                    result.fold(
                        { saved -> onMessage("${Backup.exportedMessage(n)} ${getString(R.string.saved_to_downloads, saved)}.") },
                        { e -> onMessage(getString(R.string.save_failed, name, e.message ?: e.javaClass.simpleName)) },
                    )
                }
            }
        }

        override fun shareTasks(onMessage: (String) -> Unit) {
            val name = Backup.fileName(LocalDate.now())
            try {
                val dir = File(cacheDir, "incoming").apply { mkdirs() }
                val tmp = File.createTempFile("backup", ".json", dir)
                tmp.writeText(app.tasks.export())
                val staged = Sharing.stage(this@MainActivity, tmp, name, "application/json")
                Sharing.open(this@MainActivity, listOf(staged), getString(R.string.share_backup_title), "", "")
            } catch (e: Exception) {
                onMessage(getString(R.string.share_failed))
            }
        }

        override fun importTasks(onMessage: (String) -> Unit) {
            importMessage = onMessage
            try {
                pickBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            } catch (_: ActivityNotFoundException) {
                importMessage = null
                onMessage(getString(R.string.no_file_picker))
            }
        }
    }

    private fun importFrom(uri: Uri, say: (String) -> Unit) {
        thread(name = "import") {
            val text = runCatching {
                contentResolver.openInputStream(uri)!!.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        require(out.size() <= MAX_BACKUP_BYTES) { "too large" }
                    }
                    val bytes = out.toByteArray()
                    // File.text() in a browser drops a byte-order mark; so does this.
                    bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
                }
            }
            runOnUiThread {
                val r = text.fold({ Backup.fromBackup(it) }, { Backup.Result.Error(getString(R.string.import_unreadable)) })
                when (r) {
                    is Backup.Result.Error -> say(r.error)
                    is Backup.Result.Ok -> {
                        app.tasks.dispatch(Action.Import(r.tasks))
                        say(Backup.importedMessage(r))
                    }
                }
            }
        }
    }

    private fun pickFor(intent: Intent, callback: ValueCallback<Array<Uri>>): Boolean {
        pendingFiles?.onReceiveValue(null)
        pendingFiles = callback
        return try {
            pickFiles.launch(intent)
            true
        } catch (_: ActivityNotFoundException) {
            pendingFiles = null
            false
        }
    }

    private fun openAbout() {
        startActivity(Intent(this, AboutActivity::class.java))
    }

    // -- the screen -----------------------------------------------------------

    @androidx.compose.runtime.Composable
    private fun Root() {
        Box(Modifier.fillMaxSize().background(Tm.colors.bg)) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                when (val s = screen) {
                    null -> Text(getString(R.string.migrating), color = Tm.colors.muted, modifier = Modifier.align(Alignment.Center))
                    is Screen.Setup -> key(s) {
                        SetupScreen(
                            version = BuildConfig.VERSION_NAME,
                            preselect = s.preselect,
                            address = modeState.serverAddress,
                            onConnect = { typed ->
                                Modes.connect(modeState, typed).fold({ go(it); null }, { it.message })
                            },
                            onPhone = { go(Modes.switchTo(modeState, AppMode.PHONE)) },
                            onBack = s.returnTo?.let { { Modes.back(modeState, s)?.let(::show) } },
                            onDevFlash = { flash = true },
                        )
                    }
                    Screen.Phone -> PhoneApp(
                        app.tasks,
                        phoneActions,
                        app.sync,
                        serverAddress = modeState.serverAddress,
                        request = addRequest,
                        onRequestTaken = { addRequest = null },
                    )
                    is Screen.Server -> {
                        val web = server ?: return@Box
                        BackHandler { if (!web.back()) finish() }
                        ServerScreen(
                            web = web,
                            badge = Modes.badge(modeState, AppMode.SERVER),
                            switchLabel = Modes.switchLabel(modeState, AppMode.SERVER),
                            failed = serverFailed,
                            // With one server there is nowhere to fail over to: as before, only a page that did not load says so.
                            noneReachable = watch.noneReachable && modeState.servers.size >= 2,
                            fallback = Modes.settingsFallback(web.pageSettled, web.pageAnnounced, errorShown = serverFailed != null),
                            onRetry = ::retryServer,
                            onSwitch = ::switchMode,
                            onChangeServer = ::changeServer,
                            onSettings = ::openSettings,
                        )
                    }
                    is Screen.Servers -> ServersScreen(
                        servers = modeState.servers,
                        serverMode = modeState.mode == AppMode.SERVER,
                        historyCount = app.failovers.journal.events.size,
                        actions = serverListActions,
                    )
                    is Screen.History -> HistoryScreen(
                        events = app.failovers.journal.events,
                        onClear = app.failovers::clear,
                        onBack = { show(Modes.backFrom(modeState, s)) },
                    )
                    Screen.Settings -> SettingsScreen(settingsActions)
                }
                FailoverNotice()
            }
            if (flash) DevFlashOverlay(onDone = { flash = false })
            if (askNotify) {
                AlertDialog(
                    onDismissRequest = { askNotify = false },
                    text = { Text(getString(R.string.notify_why)) },
                    confirmButton = {
                        TextButton(onClick = {
                            askNotify = false
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }) { Text(getString(R.string.notify_allow)) }
                    },
                    dismissButton = { TextButton(onClick = { askNotify = false }) { Text(getString(R.string.notify_not_now)) } },
                )
            }
        }
    }

    /** The in-app notice of a failover: a snackbar on whatever is showing, with History. */
    @androidx.compose.runtime.Composable
    private fun androidx.compose.foundation.layout.BoxScope.FailoverNotice() {
        val host = remember { SnackbarHostState() }
        val notice = app.failovers.notice
        LaunchedEffect(notice) {
            val n = notice ?: return@LaunchedEffect
            val r = host.showSnackbar(n.event.notice, actionLabel = getString(R.string.notice_history), withDismissAction = true, duration = SnackbarDuration.Long)
            app.failovers.shown(n)
            if (r == SnackbarResult.ActionPerformed) openHistory()
        }
        SnackbarHost(host, Modifier.align(Alignment.BottomCenter).padding(12.dp)) { data ->
            Snackbar(
                data,
                containerColor = Tm.colors.text,
                contentColor = Tm.colors.bg,
                actionColor = Tm.colors.bg,
                dismissActionContentColor = Tm.colors.bg,
            )
        }
    }

    private companion object {
        const val MAX_BACKUP_BYTES = 64 shl 20
    }
}
