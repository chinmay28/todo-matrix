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
