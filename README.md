# To Do Matrix

A todo app built around the **Eisenhower matrix**: every task lives in one of
four quadrants, decided by two questions — *is it important?* and *is it
urgent?*

|                   | **Urgent**              | **Not urgent**          |
| ----------------- | ----------------------- | ----------------------- |
| **Important**     | **Do** — do it now      | **Schedule** — decide when |
| **Not important** | **Delegate** — hand it off | **Later** — drop or defer |

It's a mobile-first, installable **PWA** (Vite + React + TypeScript): open it
on your phone, "Add to Home Screen", and it behaves like an app — including
offline.

## Design

- **The matrix is the home screen.** All four quadrants fit on one phone
  screen, each showing its count and the first few open tasks, with the
  Urgent/Important axes labelled — the whole system is visible at a glance.
- **Tap a quadrant to work inside it.** The focus view holds the full list,
  check-off, a completed section, and a quick-add input that files straight
  into that quadrant.
- **Adding asks only the two questions that matter.** The global **+** button
  opens a sheet with a title field and two toggles, *Important* and *Urgent*;
  the resulting quadrant is spelled out live, so the mapping teaches itself.
  (It deliberately defaults to *important, not urgent* — Schedule — because
  marking everything "do now" defeats the matrix.)
- **Tap a task to change your mind.** Rename it, move it to another quadrant
  (one tap, chips colored by destination), or delete it.
- **Nothing is mandatory beyond a title.** No due dates, tags, or projects —
  the quadrant *is* the prioritization.
- **Backups are a file you keep.** The **⋯** button exports every task as a
  JSON file (or shares it, where the browser can share files) and imports one
  back — merging, so an import never removes a task.
- **Sync is yours to turn on, and never picks for you.** Each device keeps
  its own full copy and works with nobody else reachable. Turn sync on
  (**⋯ → Sync**) and your devices come to hold the same tasks through the
  server you host; a task changed in two places while they were apart is
  shown both ways and you choose. See [Syncing devices](#syncing-devices).
- **Shortcuts open the add sheet pre-set.** `/#add=do` (or `schedule`,
  `delegate`, `later`, optionally `&title=…`) opens the add sheet for that
  quadrant; the installed PWA's long-press shortcuts and the Android app's
  launcher shortcuts and share target all use it (`src/launch.ts`).

## Android app

**[To Do Matrix for Android](docs/android.md)** asks on its first screen
where your tasks are: **Run on this phone** is a native To Do Matrix (Kotlin
and Jetpack Compose, the same screens and the same rules as the web app,
ported into `apps/android/core` and held to `src/store.ts` / `src/backup.ts`
by their own tests) with the tasks on the phone, and no network at all unless
you turn on [sync](#syncing-devices) with a server you host;
**Connect to a server** opens a self-hosted install in the app — one of a
list of servers, failing over to the next that answers when the one in use
cannot be reached, and saying so. One tap
switches between the two, losing nothing. Both have launcher shortcuts per
quadrant and a share target; the phone has a home-screen widget; backups
are the same file as the web app's. Install
[`todo-matrix.apk`](https://github.com/chinmay28/todo-matrix/releases/latest/download/todo-matrix.apk)
from the latest release. How it is built: [`apps/android`](apps/android/README.md).

## Quick start (self-host)

One command, run as root on Ubuntu / Debian / Raspberry Pi OS, installs
To Do Matrix as a hardened systemd service (same installer shape as
CountRoster's):

```bash
curl -fsSL https://raw.githubusercontent.com/chinmay28/todo-matrix/main/scripts/quickstart.sh | sudo bash
```

It clones the repo (with the full commit graph, so the version stamps
correctly), builds the PWA with Vite, and serves `dist/` with
`scripts/serve.mjs` — a dependency-free `node:http` server: the static
files (SPA fallback, immutable caching for hashed assets, `no-cache` for the
app shell and service worker so deploys are picked up) and the sync endpoint
your devices meet at ([Syncing devices](#syncing-devices)). **Re-run the same command to
upgrade**: the new bundle builds while the old one keeps serving, the web
root is swapped only after a successful build, and a failed health check
rolls back to the previous web root and server. The only server-side data is
the server's copy of the tasks of the devices that sync with it — one JSON
file in `/var/lib/todo-matrix`, outside everything an upgrade or a rollback
swaps, so neither can lose it. (Every device that syncs also holds a full
copy, and a device that does not sync keeps its tasks to itself, as before.)

To uninstall, run the same command with `--uninstall`:

```bash
curl -fsSL https://raw.githubusercontent.com/chinmay28/todo-matrix/main/scripts/quickstart.sh | sudo bash -s -- --uninstall
```

It stops and disables the `todo-matrix` service, removes its unit file and
deletes the install prefix (`/opt/todo-matrix`: source, web root, `serve.mjs`
and `sync-core.mjs`). It keeps the server's copy of the tasks
(`/var/lib/todo-matrix`; it prints the `rm` command), the `todomatrix`
service user (it prints the `userdel` command) and Node; the tasks in each
browser and phone are untouched. It is safe to run when nothing is installed.
Set the same `TODOMATRIX_*` variables you installed with if you changed the
prefix, the data directory or the user.

Configure with environment variables (all optional): `TODOMATRIX_REPO`,
`TODOMATRIX_REF`, `TODOMATRIX_USER`, `TODOMATRIX_PREFIX`,
`TODOMATRIX_DATA_DIR` (default `/var/lib/todo-matrix`; must be outside the
prefix), `TODOMATRIX_SYNC_ORIGINS` (other web addresses whose pages may sync
here; none by default), `PORT` (default 8688), `HOST`, `INSTALL_NODE` — see
the header of
[`scripts/quickstart.sh`](scripts/quickstart.sh).

> Installing as an app and offline use need **HTTPS** (the service worker
> requires a secure context): front the service with Tailscale Serve or a
> reverse proxy (Caddy/nginx) rather than exposing plain HTTP.

## Local-first

Tasks are stored in the browser's `localStorage` on the device, and there is
no account. Every device — each browser, each installed PWA, the Android
app's phone mode, its *Connect to a server* web view — holds its own complete
copy and reads and writes only that; nothing it does waits on a network.
Until sync is turned on, on that device, that copy is the only one: a
self-hosted `serve.mjs` only serves it the files. Loading is defensive (a
corrupt value is dropped, never thrown) and the storage key is versioned
(`todo-matrix/v1`) so a future schema change can migrate; sync keeps its
bookkeeping under keys of its own (`todo-matrix/sync/v1`,
`todo-matrix/sync-settings/v1`) and leaves that one, and the backup file,
exactly as they were.

## Syncing devices

Turn sync on and your devices hold the same tasks, through the To Do Matrix
server you host. The server is a meeting point, not the owner: it holds one
more copy (a JSON file) so that two devices need not be awake at the same
time, and any device carries on by itself when it is not there.

**Turning it on** — per device, and off until you do:

- *A browser or installed PWA* opened from your server: **⋯ → Sync → Sync
  with this server**. (The button is offered only when the server answers
  for sync; a static host or an older install shows just the address field.)
  To sync with a different server, type its address instead — that server
  must list this page's address in `TODOMATRIX_SYNC_ORIGINS`.
- *The Android app, Run on this phone*: **⋯ → Sync**, type the server's
  address (`pi.local:8688`), **Sync with it**.
- *The Android app, Connect to a server*: it is the server's page — as in a
  browser.

Sync only turns on if a first exchange with the server works, so a mistyped
address is said at once. **The first sync is a merge, never a replace**: what
the device has and what the server has are both kept.

**After that** a device exchanges with the server a moment after any change,
every 30 seconds while it is open, when it comes back online or to the
front, and on **Sync now**. When the server cannot be reached — it is down,
the device is offline, you are away from home — nothing changes on the
device: every screen works, changes are kept, and the next exchange that
works carries them. The menu says when it last synced and, if the last try
failed, why.

**Conflicts are asked, never guessed.** Changes to *different* tasks never
conflict, and the same change made twice is not one either. But when *one*
task was changed on two devices while they were apart — or changed on one and
deleted on the other — neither is overwritten. Every device shows a notice
above the matrix; it opens a sheet with the versions side by side (title,
quadrant, done or not — or "Deleted") and a button under each. Until you
choose, each device goes on showing its own version, and everything else
keeps syncing. Choose once, on any device, and the choice travels to the
others as an ordinary newer version. (If two devices choose differently
before they are next in touch, that is two changes to one task again, and it
is asked again.)

**How it works.** Each device counts its own changes per task (a version
vector: device id → count), and a deletion is kept as a marker rather than
forgotten, so "deleted there" is never mistaken for "new here". One request
(`POST /api/sync/exchange`) carries the device's copy up and the server's
back; both sides fold the other's in with the same code
([`scripts/sync-core.mjs`](scripts/sync-core.mjs) — the page and the server
import the one file; the Android app's Kotlin port is held to it by shared
case files). A version that has seen everything another has replaces it; two
that have not are kept side by side — that is a conflict, and it travels
like any other state, which is how a conflict that met at the server can be
answered from whichever device you pick up. An exchange can be lost or
repeated without harm.

**The server's side.** `serve.mjs` keeps its copy in the file named by
`--data` / `TODOMATRIX_DATA` (default `todo-matrix-sync.json` in the working
directory; `/var/lib/todo-matrix/sync.json` as installed; `off`
makes it a static server again), written atomically. A missing file is an
empty server and the devices fill it again; one that does not read is set
aside (`….unreadable-<time>.json`), never overwritten; one from a newer
version is left alone and sync refused until the server is updated.
`GET /api/sync` says what it holds. There is **no authentication**, like the
rest of the server: anyone who can reach it can read and change the tasks
synced to it — keep it on a network you trust (a LAN, Tailscale) or behind a
proxy that authenticates. Pages on other web addresses cannot sync with it
unless listed in `--sync-origins` / `TODOMATRIX_SYNC_ORIGINS`.

Good to know: turning sync off deletes nothing anywhere; a backup file is
still just your tasks (no sync bookkeeping) and importing one counts as
changes made on that device; deleted-task markers are kept for good (they
are tiny); and clearing a browser's storage makes it a new device, whose
first sync merges.

## Versioning

Versions are calendar-based, `vYEAR.MONTH.<commit count>` (the scheme shared
with [sand-vault](https://github.com/chinmay28/sand-vault)): `v2026.11.311` is
the 311th commit, made in November 2026. YEAR.MONTH is the month of HEAD's
**committer date**, in the committer's own timezone, so nobody bumps anything:
the line moves with the first commit of a new month, and a rebuild of an old
commit still names the version it shipped as. It is never the build clock.
[`scripts/version.mjs`](scripts/version.mjs) is the one place the number is
assembled (`--patch` prints the count, `--date` the commit's `YYYY-MM`); Vite
inlines it into the bundle (`define`) and the Android build stamps the same
string and count into the APK, so the header, the APK and the release agree.
Without git (a tarball) it falls back to the build month and patch `0`.

The count needs the full commit graph: a `--depth 1` clone answers it with
`1`, silently, so `version.mjs` refuses a shallow repo (reports 0 instead of
the fake count). Clone with `--filter=blob:none` if you want a cheap clone
that still versions correctly. The running version shows under the app name
in the header; **don't assert the literal version string in a test** — it
changes with every commit.

## Commands

Requires Node >= 20.

```bash
npm install
npm run dev        # http://localhost:5173 (also reachable on your tailnet)
npm test           # vitest (store, sync, server, component, bridge tests) + the icon drift check
npm run typecheck  # tsc --noEmit
npm run build      # typecheck + production bundle in dist/
npm run preview    # serve the production build
```

To try it from a phone during development, run `npm run dev -- --host` and open
the machine's address; `.ts.net` hosts (Tailscale MagicDNS) are pre-allowed.

## Layout

```
src/types.ts          quadrant definitions + the importance/urgency → quadrant mapping
src/store.ts          state reducer, task queries, localStorage persistence
src/backup.ts         the backup file format (export / import)
src/sync/             sync on a device: storage, the request, the engine (when to exchange), its UI and words
scripts/sync-core.mjs the merge itself — version vectors, deletions, conflicts — shared by the page and serve.mjs
src/launch.ts         the #add=… launch hash (shortcuts, share target)
src/native.ts         detection of the Android app's bridge (window.todomatrixApp)
src/app.tsx           all UI: matrix overview, quadrant focus view, bottom sheets
src/styles.css        mobile-first styling, dark mode, safe-area insets
scripts/version.mjs   the one place the version number is assembled
scripts/serve.mjs     dependency-free server: the static files and the sync endpoint (production serving path)
scripts/quickstart.sh one-command self-host installer / upgrader / uninstaller (systemd)
scripts/icons.mjs     derives every Android icon from public/icon.svg (npm run icons)
apps/android/         the Android app (Kotlin: a native phone mode, and a server mode)
docs/android.md       the Android app's user guide
```

## Releases

Pushing a `v*` tag, a manual dispatch, or a push to `main` whose version has a
`## vYEAR.MONTH.PATCH` section in [`CHANGELOG.md`](CHANGELOG.md) runs
[`release.yml`](.github/workflows/release.yml): it refuses patch 0 and a tag
that isn't its commit's version, then publishes `todo-matrix-<version>.tar.gz`
(the built `www/`, `serve.mjs` and `sync-core.mjs`), `todo-matrix.apk` and `SHA256SUMS`, with
that changelog section as the release notes.

The reducer and persistence layer are pure and UI-free (`store.ts`), so the
component layer stays a thin shell over `dispatch` — and both are covered by
tests (`store.test.ts`, `app.test.tsx`). Sync is built the same way: the
merge is pure and tested case by case with no I/O (`src/sync/core.test.ts`,
whose cases the Android suite runs too), the server's endpoint against a real
`serve.mjs` on a spare port (`src/sync/server.test.ts`), and the carrying and
scheduling around them is thin (`src/sync/engine.ts`).

## License

[AGPL-3.0-only](LICENSE).
