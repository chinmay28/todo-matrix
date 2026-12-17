# To Do Matrix on Android

The To Do Matrix app runs the matrix one of two ways — you choose on its
first screen, and can switch at any time:

- **Run on this phone** — the matrix as an app of its own, your tasks kept on
  the phone. It needs no server and no network: it works in airplane mode,
  anywhere — and, if you turn on [sync](#sync-with-your-other-devices), it
  also keeps the same tasks as your other devices.
- **Connect to a server** — the To Do Matrix you host yourself
  (`scripts/quickstart.sh`), opened in the app like a browser would.

How it works inside is in [the app's design](../apps/android/README.md).

## Install the app

Every [release](https://github.com/chinmay28/todo-matrix/releases) attaches
it as `todo-matrix.apk`, and the latest is always at:

```
https://github.com/chinmay28/todo-matrix/releases/latest/download/todo-matrix.apk
```

Open that address on the phone, download the APK, and open it. Android asks
once to let your browser install apps; allow it. A newer release installs over
the old one and keeps your tasks. It needs Android 10 or newer, and asks for
two permissions: network access, which *Connect to a server* uses, and *Run
on this phone* only if you turn on sync; and, on Android 13 and newer,
notifications — asked for only when you save a second server, so that it
can tell you when it switches to another one because the one in use cannot
be reached. Say no and it still tells you, inside the app.

### Updating from an earlier version

Earlier versions kept your tasks inside the app's web view. The first time
the new version opens, it brings them across into *Run on this phone* and
goes straight there — you see the message *Brought N tasks across from the
previous version.* Nothing is deleted on the way. (If you would rather be
safe, export a backup from the old version first: **⋯ → Export tasks**.)

## The first screen

*Where are your tasks?* Pick a card and tap **Continue**:

- **Connect to a server** — type its address: `192.168.1.20` (port 8688, the
  installer's, is assumed), `pi.local:9000`, or `https://todo.example.com`.
- **Run on this phone** — the native app.

Under it are the version of the app and the developer badge (tap it).

## Switching between the two

One tap, from either mode:

- **On the phone**, the badge in the header says **On this phone ⇄** — tap
  it to switch to your server. (Also **⋯ → Use the server**.)
- **On a server**, the page fills the screen. Open **Settings** — the
  page's **⋯ → App settings** — and the top section, *Where your tasks are*,
  names the server in use and has **Use this phone ⇄**.
- **Long-press the app's icon** for *Switch to server* / *Switch to phone*,
  and for **Settings**.

### Settings

**Settings** says where your tasks are (*On this phone*, or *Connected to*
the server in use, with its address), switches between the two in one tap,
and has **Servers…**, **Failover history**, **Reload the page** (on a
server) and **About this app**. Switching from it closes it and shows the
mode you switched to. Ways in:

- on the phone, **⋯ → Settings**;
- on a server, the page's **⋯ → App settings**;
- a server whose page is older than this app version has no *App settings*
  in its menu: then the app puts a small **⚙** button at the top of the
  page, in the middle (it is there only over such a page);
- if the page cannot be loaded, the **Settings** button on that screen;
- always: **long-press the app's icon → Settings**.

Switching moves nothing and deletes nothing: the phone keeps its tasks, the
server's page keeps its own, and each is exactly as you left it when you
come back. (The two show the same tasks only when both sync with the same
server — see below.) If you switch to a server before giving one, the app asks for the
address first; Back returns you to the phone unchanged. **⋯ → Servers…**
(or **Settings → Servers…**) lists your servers — see [Several
servers](#several-servers-and-failover).

## Run on this phone

The same matrix as the web app, screen for screen:

- **The matrix** — all four quadrants, each with its count and first tasks,
  under the *Urgent / Not urgent* and *Important / Not important* labels.
  Tap a quadrant to work inside it.
- **A quadrant** — its tasks; tap the circle to complete one, tap the task to
  rename it, move it to another quadrant or delete it. *Completed (n)*
  opens the finished ones (and *Clear* removes them). The field at the bottom
  adds straight into this quadrant.
- **+** — name the task and answer *Important?* and *Urgent?*; the quadrant
  it will go to is spelled out as you choose. It starts at *Schedule*.

### Backups: export, share, import

Tap **⋯** in the header:

- **Export tasks** saves every task, completed ones included, as
  `todo-matrix-<date>.json` in **Downloads/To Do Matrix**.
- **Share…** sends the same file through the share sheet — to Drive, mail,
  a chat. **Save to Downloads** is always first in the sheet.
- **Import tasks** opens the file picker. Importing **adds** the backup's
  tasks: a task both have takes the backup's version, and nothing is ever
  removed.

It is exactly the file the web app's **⋯** menu makes, so a backup moves
tasks between the phone app, any browser, a server's page and back.

**Uninstalling the app or clearing its storage deletes the phone's tasks**,
and Android's own backup does not copy them. Keep a backup if they matter —
or sync, which leaves a copy on your server and your other devices.

### Sync with your other devices

Off until you turn it on. Tap **⋯**, and under **Sync** type the address of
the To Do Matrix server you host (`pi.local:8688` — the app offers the one
you gave *Connect to a server*, if any) and tap **Sync with it**. It turns
on only if the server answers, and says why if it does not. The first sync is
a merge: the phone's tasks and the server's are both kept.

From then on the phone exchanges with the server when you open the app, a
moment after each change, every 30 seconds while the app is open, and on
**Sync now**. Away from the server — no signal, the server off, not at home —
the app works exactly as before; changes wait on the phone and go the next
time it is reached. The menu says when it last synced, and why not if the
last try failed. **Turn off sync** stops it and deletes nothing, on the phone
or the server.

**If its server cannot be reached** and you have other servers under
**Servers…**, sync moves to the first of them that answers — after two
tries in a row get no answer — and tells you (*Sync couldn't reach Home Pi
— switched to NAS*, also in **Failover history**). The Sync section then
says which server it is using. It stays there; turn sync off and on again
to go back. With no network at all, nothing is announced: the phone works
as before and catches up later. Your servers do not sync with each other,
but nothing is lost by the move — the phone brings its tasks to the new
server and takes that server's, and carries them back when it returns.

**When the same task was changed in two places.** Changes to different tasks
simply combine. If one task was changed on the phone and on another device
while they were apart (or changed on one and deleted on the other), neither
is overwritten: a notice appears above the matrix — *A task was changed on
this phone and on another while they were apart. Choose which to keep ›* —
and tapping it shows the versions side by side, each with its title,
quadrant and done or not (or *Deleted*), and a **Keep this one** / **Keep it
deleted** button. Until you choose, the phone keeps showing its own version
and everything else keeps syncing. You can answer on any device; the answer
reaches the others by itself.

The server has no password: anyone on its network can read and change what
is synced to it, so keep it on a network you trust. A backup file is still
just your tasks, and importing one counts as changes made on this phone.

## Connect to a server

The page is your server's To Do Matrix, exactly as a browser shows it,
including its **⋯** backup menu (export saves to *Downloads/To Do Matrix*,
share opens the share sheet, import opens the file picker).

**Be aware of where those tasks are:** the page keeps its tasks in the
storage of the browser showing it. In this app, that is the app's web view,
**on this phone**. Until you turn on sync in the page's own menu (**⋯ → Sync
→ Sync with this server**), they are not the tasks of the same server opened
in your laptop's browser, and not the phone mode's. With sync on — there, in
the laptop's browser, and in *Run on this phone* if you like — they all hold
the same tasks. Without it, a backup file moves tasks between any of them.

If the page cannot be loaded, the app says so, with **Retry**, **Servers…**,
**Use this phone** and **Settings**. Only the server in use is opened inside the app;
other links open in your browser.

### Several servers and failover

**Settings → Servers…** (on the phone also **⋯ → Servers…**) lists the servers you have given the app, in order. Add
one with its address and, if you like, a name (*Home Pi*); **Edit**,
**Remove**, **↑ / ↓** to reorder, and **Use** to open one now. The same
address twice is refused. The server you are using cannot be removed while
it is the only one — add another first, or **Use this phone**.

While a server's page is open, the app checks every 15 seconds that it
answers. If it does not, twice in a row (one lost packet moves nobody), the
app opens the **first server in your list that answers**, at its start page,
and says so: *Couldn't reach Home Pi — switched to NAS*, at the bottom of
the screen, with **History**, and as a notification. It does not switch
back by itself when the first one returns — you might be in the middle of
something; tap **Use** on it when you want it. If none answers, the page
stays, a slim line above it says *None of your servers can be reached*
with **Retry** — only while that is so; Settings says it too — and the app
keeps trying them all; the first to answer is
opened. With only one server nothing changes from before: the app says when
the page cannot be loaded, and reloads it by itself once the server is back.

**Failover history** (in Settings, on the Servers screen, or **History** on the notice)
lists the last 20 switches — when, from which server to which, and why
(*timed out*, *connection refused*, *name not found*, *HTTP 503*, *not a To
Do Matrix server*) — newest first, with **Clear**. Switching by hand is not
listed. The app checks only while a server's page is on screen and the app
is open; never in the background, never in *Run on this phone*.

**Each server's page has its own tasks on this phone.** As above, the page
keeps its tasks in this phone's storage for that address — so after a
switch to another server you see that server's page with *its* copy. To
have the same tasks on all of them, turn on sync in each page's **⋯ →
Sync**. (To Do Matrix servers do not sync with each other; devices carry
tasks between them, and a page can sync with a server other than its own if
that server lists it in `TODOMATRIX_SYNC_ORIGINS`.)

## Adding from outside the app

- **Long-press the app's icon** for *Add to Do*, *Add to Schedule*, *Add to
  Delegate* and *Add to Later*: the add sheet opens set to that quadrant, in
  the mode you are using.
- **Share text to it.** *To Do Matrix* in any share sheet takes the text as a
  new task's title — a page from the browser becomes *its title — its
  address*. You choose the quadrant before adding.

## The widget

Add the **To Do Matrix** widget from your launcher's widget list: the
phone's four quadrants with their open counts. Tap a quadrant to add a task
to it on the phone (the app switches to *Run on this phone* if you were on a
server). A server's page keeps its tasks where the widget cannot read them,
so the widget always shows the phone's — which are the same tasks when both
sync with the same server.

## About

**⋯ → About this app** (or **Settings → About this app**, or a server
page's **⋯ → About this app**) shows the installed
version — the same `vYEAR.MONTH.PATCH` the web app shows under its name —
and the developer badge.

## Not here

- **Syncing without a server.** Devices meet at the To Do Matrix server you
  host; two phones do not sync directly with each other.
- **Syncing in the background.** The phone syncs while the app is open.
- **Reminders and notifications.** The matrix has no due dates.
