# Changelog

Releases are `vYEAR.MONTH.PATCH` — a calendar version, where YEAR.MONTH is the
month of the release's commit and the patch number is the repository's commit
count, so `v2026.11.42` is the 42nd commit, made in November 2026. See
[`scripts/version.mjs`](./scripts/version.mjs).

Each section below is the body of the corresponding GitHub release, and is
also what publishes it: the release workflow builds a commit only when this
file has a heading naming that commit's version exactly. A push to `main`
without one is an ordinary commit and is skipped; a tag without one fails.
`## Unreleased` never matches a version — rename it to the version when
cutting the release.

## v2026.12.18

### Android: the bar above a server's page moves into Settings

In *Connect to a server* the page now fills the screen: the bar above it
(the server's `host:port`, **Use this phone ⇄**, **⋮**) is gone. What it
did is in the app's new **Settings** screen, whose first section, *Where
your tasks are*, names the mode and the server in use and has the one-tap
switch, next to **Servers…** and **Failover history**; **Reload the page**
and **About this app** are there too. Settings opens from the phone's
**⋯ → Settings**, a server page's **⋯ → App settings**, the cannot-reach
screen, and **long-press the app icon → Settings**. A server whose page is
older than this — and so has no *App settings* entry — gets a small ⚙
button over the top of the page instead, which the app shows only when the
page has not said it offers its own (the bridge's new `settings()` and
`settingsShown()`; they do nothing in a browser). *None of your servers can
be reached* is now a slim line above the page, there only while it holds.
The phone mode's badge, the launcher's *Switch to …* shortcut and failover
are unchanged.

## v2026.12.17

### Android: several servers, and automatic failover

*Connect to a server* now holds a list of servers instead of one address
(**⋮ / ⋯ → Servers…**): add them with an optional name, reorder, edit,
remove, and **Use** any one now. The address you had becomes the first and
only entry.

- **Failover.** While a server's page is open, the app checks every 15
  seconds that it answers (its page, `GET /`, so it works with sync off). Two
  misses in a row, or a page that does not load and a miss after it, and the
  app opens the first server in your list that answers. It does not switch
  back by itself. If none answers it says so and keeps trying them all.
- **You are told.** *Couldn't reach A — switched to B* appears in the app
  (with **History**) and as a notification on the new *Server failover*
  channel. The app now asks for the notification permission (Android 13+),
  only when you save a second server; without it the in-app notice still
  shows.
- **Failover history** keeps the last 20 events — when, from, to and why —
  across restarts, with **Clear**.
- **Run on this phone's sync fails over too**: when its server cannot be
  reached it moves to the first of your servers that answers, announced the
  same way. With no network at all nothing is announced.

## v2026.12.16

### Sync between devices

Your devices can now hold the same tasks. Each one — a browser, an installed
PWA, the Android app — still keeps its own complete copy and works by itself;
turn sync on (**⋯ → Sync**) and it also exchanges with the To Do Matrix
server you host, a moment after every change, every 30 seconds while open,
and when it comes back online. When the server or the network is away,
nothing changes on the device, and it catches up when they return.

- **Off until you turn it on, per device**, and the first sync is a merge:
  what the device has and what the server has are both kept.
- **Conflicts are asked, never guessed.** Different tasks never conflict. One
  task changed in two places while they were apart (or changed in one and
  deleted in the other) is not overwritten: a notice appears above the
  matrix on every device, and a sheet shows the versions side by side for
  you to choose. Choose once, anywhere; it travels to the rest.
- **The server** (`scripts/serve.mjs`) gains `POST /api/sync/exchange` and
  `GET /api/sync`, and keeps its copy in one JSON file, written atomically
  (`--data` / `TODOMATRIX_DATA`; `off` for a static server as before). It is
  still dependency-free, and still has no authentication — keep it on a
  network you trust. Pages served from other addresses can sync with it only
  if listed in `--sync-origins` / `TODOMATRIX_SYNC_ORIGINS`.
- **The installer** (`scripts/quickstart.sh`) gives the service a data
  directory, `/var/lib/todo-matrix` (`TODOMATRIX_DATA_DIR`), outside the web
  root an upgrade swaps: upgrades and rollbacks leave it alone, and
  `--uninstall` keeps it and prints how to remove it. Re-run the installer to
  get sync on an existing install. It now installs `sync-core.mjs` beside
  `serve.mjs`, and the release tarball carries both.
- **Android, Run on this phone**: the same sync, natively — **⋯ → Sync**,
  the server's address, and the same notice and sheet in the same words. The
  merge is a Kotlin port held to the web one by shared case files. The tasks
  file and the backup format are unchanged; sync's bookkeeping is a separate
  file that an exported backup does not include. The app still asks for no
  permission but INTERNET.
- **Android, Connect to a server**: it is the server's page, so it syncs
  from the page's own menu, as in a browser.
- Nothing about stored tasks or backup files changed; two tabs of one
  browser now also stay in step with each other.

## v2026.11.15

### To Do Matrix for Android: run on this phone, or connect to a server

The app now opens on SAND Vault's first screen — *Where are your tasks?* —
with two cards:

- **Run on this phone**: a native To Do Matrix (Kotlin, Jetpack Compose)
  that looks and behaves like the web app — the four-quadrant matrix with
  counts, first tasks and the axis labels; each quadrant's focus view with
  check-off, the completed section and quick-add; the **+** sheet with
  *Important* / *Urgent* (starting at Schedule) and the live quadrant; rename,
  move and delete; the web app's colours, light and dark. The rules are the
  web app's own, ported (`src/store.ts`, `src/backup.ts`) and held to it by
  their test cases. Tasks are a file on the phone; nothing goes on the
  network.
- **Connect to a server**: your self-hosted To Do Matrix (`quickstart.sh`)
  in the app, locked to its address, with its ⋯ backup menu working (export
  to Downloads, share, import). Note that the self-hosted app keeps its tasks
  in the browser showing it — here, the app's web view on this phone — not on
  the server.

**Switching is one tap** from either mode's main screen (the header badge
*On this phone ⇄*, or the server bar's *Use this phone ⇄*), from the ⋯ / ⋮
menus, and from the launcher's *Switch to server / Switch to phone*. It moves
and deletes nothing: each mode keeps its own tasks, and the server address is
remembered.

**Your tasks come with you.** On the first launch after updating, the tasks
the earlier version kept in its web view are brought into *Run on this
phone*, and the app opens straight there. The old copy is only read, never
removed. (Exporting a backup from the old version first does no harm.)

**Backups are the same file** the web app's ⋯ menu makes — byte for byte —
so tasks move between the phone, any browser and a server's page. Importing
merges, and never removes a task.

Launcher shortcuts (*Add to Do* …) and sharing text to the app work in both
modes; the widget shows the phone's counts and adds there. The *About*
launcher shortcut is gone (About is in both modes' menus), replaced by the
switch.

The app now asks for one permission, network access, used only by *Connect
to a server*. The APK no longer carries the web app, and `npm run
build:android` is gone.

## v2026.11.13

**Downloads:** **`todo-matrix.apk`** (new: To Do Matrix for Android — on the
phone, open
`https://github.com/chinmay28/todo-matrix/releases/latest/download/todo-matrix.apk`
and install it; see [`docs/android.md`](./docs/android.md)) and
`todo-matrix-<version>.tar.gz` (the built web app and its static server, as
the self-host installer lays them out). Both are in `SHA256SUMS`.

### To Do Matrix for Android

The matrix as an app of its own. The whole web app is inside the APK, so it
needs no server, no network and no permissions, and works offline from the
moment it is installed; tasks are kept on the phone and survive upgrades.

- **Launcher shortcuts:** long-press the icon for *Add to Do*, *Schedule*,
  *Delegate* or *Later* — the add sheet opens already set to that quadrant.
- **Share to it:** text shared from any app becomes a new task's title.
- **Widget:** the four quadrants' open counts on the home screen; tap one to
  add to it.
- **Backups** save to *Downloads/To Do Matrix* or go out through the share
  sheet, and import from the file picker.
- **About** shows the installed version and the developer badge.

### Backups in the web app

**⋯** in the header exports every task as a JSON file, shares it where the
browser can share files, and imports one back. Importing merges: a task both
sides have takes the backup's version, and nothing is ever removed. The same
file moves tasks between browsers and the Android app.

### Add shortcuts in the web app

`/#add=do` (or `schedule`, `delegate`, `later`, optionally `&title=…`) opens
the add sheet pre-set, and the installed PWA's long-press menu offers the four
*Add to …* shortcuts.

### Versioning follows the commit

YEAR.MONTH is now the month of the commit being built rather than constants in
`scripts/version.mjs`, so nothing needs bumping when a month turns; the same
commit always builds the same version.
