# To Do Matrix for Android

The Android app (`apps/android`) runs To Do Matrix one of two ways, chosen on
its first screen (SAND Vault's): **Connect to a server** — a self-hosted To
Do Matrix in an origin-locked web view — or **Run on this phone** — a native
Kotlin/Compose To Do Matrix with its tasks in a file on the phone, synced
with a server when that is turned on. This page
is how it is put together and why. Using it is in the
[guide](../../docs/android.md).

```
 ┌──────────────────────────────── the phone ─────────────────────────────────┐
 │ MainActivity (Compose)  —  core/Modes decides what shows                   │
 │                                                                            │
 │  first screen ── SetupScreen: two cards, Continue, version, badge          │
 │                                                                            │
 │  Run on this phone ── PhoneApp: matrix · focus · add/task/menu sheets       │
 │        │                 core/Store (src/store.ts) · core/Backup            │
 │        ▼                                                                   │
 │     TaskBook ── files/tasks.json  (a backup file, rewritten atomically)     │
 │        │   └── CountsWidget (reads it; redrawn on every change)             │
 │        └── SyncRunner ⇄ core/PhoneSync ── files/sync.json                   │
 │               POST <server>/api/sync/exchange  (off until turned on)        │
 │                                                                            │
 │  Connect to a server ── ServerWeb: WebView locked to the server in use      │
 │        core/ServerList (ordered) · ServerWatch ⇄ core/Failover + ServerProbe│
 │        todomatrix-bridge.js ⇄ PageBridge (export, share, About)            │
 │        page's own tasks: that origin's localStorage, on this phone;         │
 │        the page syncs them with its server itself (its own fetch)           │
 │                                                                            │
 │  intents: #add / ADD (shortcuts, widget) · SEND (share) · SWITCH (launcher) │
 └────────────────────────────────────────────────────────────────────────────┘
```

## Two modes, kept apart

`core/Modes.kt` holds every decision about them, with `ModesTest`:

- **What a launch shows**: the first screen until it is answered, then the
  chosen mode directly. The choice and the servers (`core/ServerList`: the
  ordered list and which one is in use) are kept in the app's preferences
  (`ModeStore`).
- **The switch is one tap** — the phone mode's mode badge in the header
  (and ⋯ → *Use the server*), the first section of **Settings** (*Where your
  tasks are*: the mode, the server in use, *Use this phone* / *Use the
  server (…)*, next to *Servers…* and *Failover history*), and the
  launcher's dynamic shortcut *Switch to phone / Switch to server*
  (`Shortcuts.kt`). Every one of them is `Modes.switchTo`; Settings closes
  and the new mode shows.
- **Nothing of the app's sits above a server's page.** There used to be a
  bar there (`host:port`, *Use this phone*, ⋮); it is gone, and what it did
  is in Settings (`ui/SettingsScreen.kt`, `Screen.Settings`). Settings is
  reachable in every mode and against every server: the phone mode's ⋯ →
  *Settings*; the launcher's static *Settings* shortcut
  (`res/xml/shortcuts.xml`, action `SETTINGS`, `Launches.settings`); a
  server's page through the bridge (⋯ → *App settings*, `settings()`); the
  cannot-reach screen's *Settings*; and, over a page that offers no such
  entry (a server older than it), a small translucent ⚙ button of the
  app's own at the top centre — the page's header has its brand at the
  start and ⋯ at the end, its + at the bottom end. **The handshake**: the
  page's app shell calls `todomatrixApp.settingsShown()` once as it starts
  (the entry lives in its ⋯ sheet, which mounts only when opened; see
  `src/native.ts` `appSettings()`, used only when the bridge has it, so a
  browser and an older app see nothing). `Modes.settingsFallback(page
  loaded, page announced, cannot-reach shown)` decides the button, with
  `ModesTest`; "loaded" is `onPageFinished` plus 1.5 s (`ServerWeb`), so a
  page about to announce itself does not flash it. While none of the
  servers answers, a slim line above the page says so with *Retry* — only
  while that holds — and Settings says it too.
- **Switching is lossless and instant**: only the remembered mode changes.
  The phone's tasks file and the server's web storage are never moved,
  merged or deleted by a switch. (They hold the same tasks only when both
  sync with the same server, each as a device of its own.) Switching to a server when none is set yet
  opens the first screen with the server card chosen; Continue connects and
  remembers it, Back returns to the phone mode unchanged
  (`Screen.Setup.returnTo`). The server's `ServerWeb` is kept alive while the
  phone mode shows, so switching back does not even reload it. "The
  remembered server address" is the remembered list and which entry is in
  use: a switch changes neither.

## Run on this phone: the native app

The web app's screens, natively (Jetpack Compose + Material 3, this mode
only), with the same information architecture and words: the four-quadrant
home screen with counts, first three open tasks and the *Urgent / Not
urgent / Important / Not important* axis labels; the focus view per quadrant
(check-off, a collapsible *Completed (n)* section with *Clear*, quick-add
pinned at the bottom); the **+** sheet with *Important* / *Urgent* toggles,
defaulting to Schedule, with the live "→ Schedule · decide when"; the task
sheet (rename, *Move to* chips in the destination's colour, delete); and the
⋯ sheet (backup, sync, mode, About); and, while a conflict waits, the notice
above the matrix and the *Which one is right?* sheet. The colours are `src/styles.css`'s tokens,
light and dark (`ui/Theme.kt`, mirrored in `res/values{,-night}/colors.xml`).

**The logic is the web app's, ported into `:core` and held to it by tests:**

| Web | `:core` | Held by |
|---|---|---|
| `src/types.ts` | `Quadrant` (ids, names, hints, the two answers) | `QuadrantTest` reads `src/types.ts` |
| `src/store.ts` reducer, `openTasks`, `doneTasks`, `openCounts`, `load`/`save`, `isTask` | `Store`, `Task`, `State`, `Action` | `StoreTest` — `src/store.test.ts` case for case, plus more |
| `src/backup.ts` | `Backup` (+ `Json`, `Iso`) | `BackupTest` — `src/backup.test.ts` case for case; golden files shared with the web suite |
| `scripts/sync-core.mjs` (the merge) | `Sync` (`Version`, `Replica`, `Change`, `Conflict`) | `SyncCasesTest` runs `sync-cases.json`, which `src/sync/core.test.ts` writes from the web merge's own answers and fails on if it drifts |
| `src/sync/words.ts` | `SyncWords`, `SyncFailure` | the `words` cases in the same file |
| `src/sync/engine.ts` (what to send, what an answer changes) | `PhoneSync`, `SyncSettings` | `PhoneSyncTest`; `SyncCasesTest` reads its constants out of the web source |

`core/Json` is a small strict JSON reader/writer with JavaScript's rules
(insertion-ordered keys, `JSON.stringify`'s escaping and indentation,
`JSON.parse`'s refusals), because the backup must be **the same bytes**: the
golden files in `core/src/test/resources/` were written by the web app's
`toBackup`, and both `BackupTest` and `src/backup.test.ts` check that each
side reproduces them exactly. Change the format on one side and both suites
fail.

**Storage** is `files/tasks.json`, which *is* a backup file (`TaskBook`):
rewritten whole after every change through `AtomicFile`, so a crash leaves
the old or the new file. A file that does not read as a backup is renamed
`tasks.unreadable-<time>.json` and never written over. Import merges by id
and never deletes, as on the web.

### Sync

The phone mode is one more device of the web app's sync (README, *Syncing
devices*): the same merge, the same one-request exchange with a
`scripts/serve.mjs`, the same words on screen.

- **`core/Sync`** is `scripts/sync-core.mjs` in Kotlin: per-task versions
  under version vectors, deletions kept as markers, a version that has seen
  everything another has replaces it, two that have not are kept side by
  side (a conflict), and a pick is the merge of what it saw plus one more
  change by this phone — so two devices that pick differently are asked
  again rather than silently differing. It is pure, and held to the web
  implementation by `core/src/test/resources/sync-cases.json`: inputs from
  `src/sync/cases.ts`, expected answers computed by the web merge
  (`UPDATE_SYNC_CASES=1 npm test` rewrites it; without that the web suite
  fails if it is stale). Change the merge on one side and both suites fail.
- **`core/PhoneSync`** is the two halves of an exchange around the request:
  `outgoing()` counts whatever changed in the `TaskBook` (by comparing it to
  the replica — every way of changing tasks is covered, import included) and
  gives the body; `incoming()` folds the answer in and applies what it
  changes through `Action.Sync`, compare-and-set, so an edit made while a
  request was out is never written over. Tasks are written before the
  replica, so a crash between them reads next time as a change that agrees
  with the server, not a conflict.
- **`SyncRunner`** (`:app`) is only the carrying: an `HttpURLConnection`
  POST of JSON on one background thread, and a main-thread `Handler` for
  *when* — on coming to the front, every 30 s while there, 1.5 s after a
  change, on **Sync now**; one request at a time. A failure changes nothing
  on the phone. A server that comes back is found by the timer, so the app
  needs no network-state permission.
- **Failover**: every exchange is also a probe of its server, fed to
  `core/Failover` (the server mode's policy, below). Two in a row with no
  answer or a 5xx declare it unreachable, and sync moves to the first of the
  servers of *Connect to a server* — in their order, after its own
  (`SyncSettings.candidates`) — that answers a probe; it stays there (no
  fail-back; turning sync on again starts over on its own server), and the
  move is announced and journalled like the server mode's, marked *Sync*.
  An answer that only that server's settings can change (404, 403, 409) is
  shown, not routed around. When *no* server answers nothing is announced:
  the phone mode is meant to work with no network at all, and the Sync
  section already says the server cannot be reached. To Do Matrix servers
  do not sync with each other, but the merge works between any two
  instances, so a phone that moved simply carries tasks between them.
- **Storage**: `files/sync.json` (the replica: this phone's instance id,
  versions, deletion markers, waiting conflicts), written like the tasks
  file and set aside as `sync.unreadable-<time>.json` if it does not read —
  the phone then starts as a new device and its next sync merges.
  `files/tasks.json` and the backup format are untouched (`BackupTest`'s
  golden bytes still hold), and an exported backup carries none of it.
  Whether sync is on, the address, the server it moved to (if it did) and
  the last time are in the app's preferences (`SyncSettingsStore`).
- **Conflicts** show as on the web: `PhoneSync.conflicts` drives the notice
  on the matrix and `ConflictSheet` (`ui/Sheets.kt`), whose every string is
  `SyncWords`.

## Connect to a server

`ServerWeb` is the web view; `core/ServerOrigin` reads the address typed on
the first screen (no scheme → `http`, bare host → serve.mjs's port 8688) and
`core/NavigationPolicy` keeps the view on that one origin (other links go to
the phone; `javascript:`, `file:`, `content:` are refused). A bad certificate
is never proceeded past. The page bridge (`assets/todomatrix-bridge.js` +
`PageBridge`, origin-locked to the server) is what makes the page's ⋯
export, share and import work in a web view:

| Page does | Bridge sends | App does |
|---|---|---|
| clicks `<a download href="blob:…">` (Export tasks) | `begin`, `chunk`…, `end` with action `save` | writes it to *Downloads/To Do Matrix* |
| `navigator.share({ files })` (Share…) | each file as `stage`, then `share` | opens the share sheet, *Save to Downloads* first |
| `todomatrixApp.about()` | `about` | opens `AboutActivity` |
| `todomatrixApp.settings()` (⋯ → App settings) | `settings` | opens Settings |
| `todomatrixApp.settingsShown()` (as the page starts) | `settings-shown` | no ⚙ button of the app's over this page |
| `todomatrixApp.counts(c)` | `counts` | nothing: the widget is the phone mode's |

**The page is a device of its own.** It keeps its tasks in localStorage for
its origin, which in this mode is this web view's, on this phone, and syncs
them with its server when that is turned on in its own menu — a `fetch` to
its own origin, which nothing here intercepts (`NavigationPolicy` governs
navigations only; the bridge does not touch `fetch`). It is not the phone
mode's copy: the two are separate devices that hold the same tasks when both
sync with the same server. That is said on the first screen and in the
guide.

### Several servers, and failover

*Connect to a server* holds an ordered list of servers (`core/ServerList`:
an address — read by `ServerOrigin.parse`, so the same address typed two ways
is one server, and a repeat is refused — and an optional name), edited on the
**Servers** screen (`ui/ServersScreen.kt`, reached from Settings / ⋯ → *Servers…*):
add, edit, remove, move up and down, and **Use** one now. The order is the
order failover tries them; one is *in use*, and the web view's origin lock
(`NavigationPolicy`, `PageBridge`) is that one's — using another builds a
new `ServerWeb` for it. The last server cannot be removed while the server
mode is in use (the way out is *Use this phone*). A phone updated from a
version with one address finds it as the only entry (`ServerList.migrate`);
the address in use is still written where that version kept it.

While a server's page is on screen and the app is in front — never in the
background, never in the phone mode — `ServerWatch` (`:app`, a main-thread
`Handler`) runs `core/Failover`, a pure state machine with `FailoverTest`
holding every rule:

- the server in use is probed every 15 s (`core/ServerProbe`: `GET /` with
  5 s to connect and 5 s per read, judged by `core/ServerHealth`);
- a main-frame load error in the web view (`onReceivedError`, not an HTTP
  answer) is a failed probe, re-probed at once;
- **two consecutive** failures declare it unreachable (a first one is
  re-probed after 3 s); then the others are probed, all at once, and the
  first **in list order** that answers is switched to — its start page, not
  the same path. The list is never reordered;
- if none answers, the page stays (it works from this phone's storage), a
  slim line above it says so with **Retry** (only while that holds; Settings
  shows it too), every server is probed every
  15 s, and the first to answer is switched to — or, if it is the one in
  use, reloaded, which is not a switch and is not journalled;
- with **one** server there is nowhere to fail over to: nothing is
  announced or journalled and the app behaves as before (the cannot-reach
  screen when the page does not load), except that it reloads by itself
  once that server answers again;
- **no automatic fail-back**: `Failover.FAIL_BACK` is the one line to change.

**What "healthy" means here.** `scripts/serve.mjs` has `/healthz`, but it
answers a bare `{"ok":true}` that any server could, and `/api/sync` answers
only where sync is on. Failover must not depend on sync, so a server is
healthy when `GET /` answers 200 with the app shell — `index.html`, which
names To Do Matrix in its `<title>` and `apple-mobile-web-app-title`. That
is exactly what the web view loads, it works with any static host, and
`ServerProbeTest` reads the repository's `index.html`, so a shell that
stopped saying so fails there. Anything else is a failure with a reason in
plain words (`core/Reasons`: *timed out*, *connection refused*, *name not
found*, *HTTP 503*, *not a To Do Matrix server*, …). `ServerProbeTest`
runs the probe against real servers on ephemeral ports: the shell, another
app, 503, a closed port, a server that never answers.

**Announcing it** (`Failovers`, shared with the phone mode's sync): every
automatic switch shows a snackbar on whatever is on screen — *Couldn't reach
A — switched to B*, with **History** — and posts a notification on the
*Server failover* channel (default importance; tapping it opens the app).
*None reachable* is announced once, when it starts, and only when there was
another server to try. The last 20 events (`core/FailoverJournal`: time,
kind, from, to, reason; newest first; a stored journal that does not read is
dropped, never thrown) are kept in the app's preferences as JSON and shown
on **Failover history**, with **Clear**. A switch made by hand is not one.

**Each server's page is still a device of its own**, with its own
localStorage for its origin. Failing over to B shows B's page with B's
copy; they hold the same tasks only when the pages sync (each page's ⋯ →
Sync, with the same server or servers that devices carry tasks between).
The guide says so.

## Coming from an earlier version

Versions before this one were the web app inside the APK, with the tasks in
the web view's localStorage on `https://appassets.androidplatform.net`. On
the first launch after the update (`core/Legacy`, `LegacyReader`) a web view
nobody sees opens a blank page on that origin — answered by the app, never
the network — and reads `todo-matrix/v1` with one script. The tasks are
adopted into the phone mode (only ids it does not hold yet, so a retry never
overwrites), and someone who had tasks goes straight into *Run on this
phone*, skipping the first screen. The old storage is only read, never
changed. If the read fails (no answer within 10 s), nothing is recorded and
the next launch tries again.

## Shortcuts, share, widget

- **Launcher shortcuts** *Add to Do / Schedule / Delegate / Later*
  (`res/xml/shortcuts.xml`, action `ADD`) open the add sheet pre-set in the
  mode in use — natively, or as the page's `#add=<quadrant>` hash.
- **Share target** (`SEND text/plain`): shared text is a new task's title
  (`core/ShareText`).
- **Widget** (`CountsWidget`): the phone mode's open counts, read straight
  from `TaskBook` and redrawn after every change; a cell opens the add sheet
  in the phone mode (`EXTRA_MODE=phone`). A server's page keeps its tasks
  where nothing outside it can read them.
- **Switch** (dynamic shortcut, action `SWITCH`, `EXTRA_MODE`).
- **Settings** (static shortcut, action `SETTINGS`): the app's Settings in
  either mode — the first screen before a mode has been chosen.

## Permissions

`INTERNET`, for the server mode and the phone mode's sync, and
`POST_NOTIFICATIONS`, to announce a failover to another server (Android
13+; asked for, with one line saying why, when a second server is saved —
that is when failover becomes possible; refused, the in-app notice still
shows). Nothing else: CI fails the build if the APK asks for more. `usesCleartextTraffic` because a
LAN server is usually plain http. The phone mode makes no request unless
sync is turned on, and then only to the server named for it.

## Version

`versionName`/`versionCode` come from `-PappVersionName`/`-PappVersionCode`
(`dev`/`1` otherwise), which the release workflow sets to
`scripts/version.mjs` and its `--patch`.

## Icons

Every launcher icon is derived from `public/icon.svg` by `npm run icons`
(`scripts/icons.mjs`); `npm test` fails if a committed copy drifts. Never
edit a derived file. The shortcut icons (`drawable/ic_shortcut_*.xml`) are
hand-written vectors.

## Building

```bash
export ANDROID_HOME=/path/to/android-sdk   # platform 35, build-tools 35
cd apps/android
./gradlew -PcoreOnly :core:test             # the decisions, no SDK needed
./gradlew :app:lintDebug :app:assembleRelease
```

No Node step: the APK carries no web bundle. Releases are signed with one
fixed key from the `ANDROID_KEYSTORE_BASE64` / `ANDROID_KEYSTORE_PASSWORD`
secrets (alias `harbor`), falling back to the debug key.

## Code layout

```
apps/android/
├── core/   plain Kotlin, JVM-tested, no Android:
│           Quadrant, Store (Task, State, Action), Backup (Iso, Ids), Json,
│           TaskBook (+ TaskFile), Modes (AppMode, ModeState, Screen),
│           Sync (Version, Replica, Change, Conflict), PhoneSync
│           (SyncSettings), SyncWords (SyncFailure),
│           ServerOrigin, ServerList (ServerEntry), Failover (ProbeOutcome,
│           FailoverAction, Reasons), FailoverJournal (FailoverEvent),
│           ServerProbe (ServerHealth), Legacy, Launch (Launches, ShareText), Counts,
│           NavigationPolicy, Bridge, Transfers, FileNames, AcceptTypes, DevFlash
└── app/    the Android shell around it:
            MainActivity, TodoMatrixApp (TaskFileStore, ModeStore,
            SyncSettingsStore), SyncRunner, ServerWatch, Failovers,
            ui/ (Theme, Parts, PhoneApp, Sheets, SetupScreen, ServerScreen,
            SettingsScreen, ServersScreen + HistoryScreen, DevMark), ServerWeb, PageBridge +
            assets/todomatrix-bridge.js,
            LegacyReader, CountsWidget, Shortcuts, Downloads, Sharing,
            SaveToDownloadsActivity, AboutActivity
```

## Not in the phone app yet

Nothing of the web app's: every screen and action is ported, sync included.
The phone syncs only while the app is open (no background work), and only
through a server — two phones do not sync with each other directly. Android's
own backup does not copy the tasks (`allowBackup="false"`).
