# To Do Matrix on Android

The To Do Matrix app runs the matrix one of two ways — you choose on its
first screen, and can switch at any time:

- **Run on this phone** — the matrix as an app of its own, your tasks kept on
  the phone. No server, no network: it works in airplane mode, anywhere.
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
one permission: network access, which only *Connect to a server* uses.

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

One tap, from either mode's main screen:

- **On the phone**, the badge in the header says **On this phone ⇄** — tap
  it to switch to your server. (Also **⋯ → Use the server**.)
- **On a server**, the bar above the page names the server and has **Use
  this phone ⇄**. (Also **⋮**.)
- **Long-press the app's icon** for *Switch to server* / *Switch to phone*.

Switching moves nothing and deletes nothing: the phone keeps its tasks, the
server's page keeps its own, and each is exactly as you left it when you
come back. If you switch to a server before giving one, the app asks for the
address first; Back returns you to the phone unchanged. **⋯ → Change
server…** (or **⋮ → Change server…**) points it at another one.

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
and Android's own backup does not copy them. Keep a backup if they matter.

## Connect to a server

The page is your server's To Do Matrix, exactly as a browser shows it,
including its **⋯** backup menu (export saves to *Downloads/To Do Matrix*,
share opens the share sheet, import opens the file picker).

**Be aware of where those tasks are:** the self-hosted app has no server-side
storage — the server only serves the page, and the page keeps its tasks in
the storage of the browser showing it. In this app, that is the app's web
view, **on this phone**. They are not the tasks of the same server opened in
your laptop's browser, and not the phone mode's. Move tasks between any of
them with a backup file.

If the server cannot be reached, the app says so, with **Retry**, **Change
server…** and **Use this phone**. Only that one address is opened inside
the app; other links open in your browser.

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
so the widget always shows the phone's.

## About

**⋯ → About this app** (or **⋮ → About this app**) shows the installed
version — the same `vYEAR.MONTH.PATCH` the web app shows under its name —
and the developer badge.

## Not here

- **Syncing between devices.** A backup file is how tasks move.
- **Reminders and notifications.** The matrix has no due dates.
