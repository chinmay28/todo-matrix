package io.github.chinmay28.todomatrix.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.chinmay28.todomatrix.R
import io.github.chinmay28.todomatrix.SyncRunner
import io.github.chinmay28.todomatrix.core.Action
import io.github.chinmay28.todomatrix.core.Launch
import io.github.chinmay28.todomatrix.core.Quadrant
import io.github.chinmay28.todomatrix.core.State
import io.github.chinmay28.todomatrix.core.Store
import io.github.chinmay28.todomatrix.core.SyncWords
import io.github.chinmay28.todomatrix.core.Task
import io.github.chinmay28.todomatrix.core.TaskBook

/** What the phone mode asks of the activity around it. */
interface PhoneActions {
    val version: String

    /** The mode badge: "On this phone". */
    val badge: String

    /** The one-tap switch's label: "Use the server (pi.local:8688)" or "Use a server…". */
    val switchLabel: String

    /** Switch to the server mode (or ask for its address first). */
    fun switchMode()

    /** Ask for a (new) server address, coming back here on Back. */
    fun changeServer()

    fun exportTasks(onMessage: (String) -> Unit)
    fun shareTasks(onMessage: (String) -> Unit)
    fun importTasks(onMessage: (String) -> Unit)
    fun about()

    /** The app's Settings (where the tasks are, the switch, the servers, About). */
    fun settings()
    fun devFlash()
}

/** A request to open the add sheet; [seq] tells one launch from the next. */
data class AddRequest(val launch: Launch, val seq: Int)

private const val PREVIEW_COUNT = 3

/**
 * The phone mode: the web app's screens (src/app.tsx), natively — the
 * matrix, a quadrant's focus view, and the add / task / menu sheets — over
 * [book], the tasks on this phone. [sync] is their sync with a server, off
 * until turned on in the menu; [serverAddress] is the server mode's, offered
 * there as the one to sync with.
 */
@Composable
fun PhoneApp(
    book: TaskBook,
    actions: PhoneActions,
    sync: SyncRunner,
    serverAddress: String,
    request: AddRequest?,
    onRequestTaken: () -> Unit,
) {
    var state by remember { mutableStateOf(book.state) }
    DisposableEffect(book) {
        state = book.state
        val stop = book.listen { state = it }
        onDispose(stop)
    }
    val nav = rememberNavController()
    // The add sheet's starting point while open; the + button opens it blank.
    var adding by remember { mutableStateOf<Launch?>(null) }
    var addSeq by remember { mutableStateOf(0) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val conflicts = sync.status.conflicts

    LaunchedEffect(request?.seq) {
        if (request != null) {
            selectedId = null
            menu = false
            choosing = false
            adding = request.launch
            addSeq++
            onRequestTaken()
        }
    }

    Box(Modifier.fillMaxSize().background(Tm.colors.bg)) {
        NavHost(nav, startDestination = "matrix") {
            composable("matrix") {
                MatrixScreen(
                    state = state,
                    actions = actions,
                    conflicts = conflicts.size,
                    onConflicts = { choosing = true },
                    onOpen = { nav.navigate("focus/${it.id}") { launchSingleTop = true } },
                    onAdd = {
                        adding = Launch(null, "")
                        addSeq++
                    },
                    onMenu = { menu = true },
                )
            }
            composable("focus/{q}") { entry ->
                val q = Quadrant.of(entry.arguments?.getString("q")) ?: Quadrant.DO
                FocusScreen(state, q, book, onBack = { nav.popBackStack() }, onSelect = { selectedId = it.id })
            }
        }
    }

    adding?.let { l ->
        androidx.compose.runtime.key(addSeq) {
            AddSheet(
                initialQuadrant = l.quadrant,
                initialTitle = l.title,
                onClose = { adding = null },
                onAdd = { title, q ->
                    book.add(title, q)
                    adding = null
                },
            )
        }
    }
    if (menu) {
        MenuSheet(
            state,
            actions,
            sync,
            serverAddress,
            onConflicts = {
                menu = false
                choosing = true
            },
            onClose = { menu = false },
        )
    }
    if (choosing) ConflictSheet(conflicts, onKeep = sync::keep, onClose = { choosing = false })
    // Keep the sheet in step with the live task (closed if it was deleted).
    selectedId?.let { id ->
        val task = state.tasks.firstOrNull { it.id == id }
        if (task == null) {
            LaunchedEffect(id) { selectedId = null }
        } else {
            TaskSheet(task, book, onClose = { selectedId = null })
        }
    }
}

// ---------------------------------------------------------------------------
// Matrix overview: the whole system on one phone screen.

@Composable
private fun MatrixScreen(
    state: State,
    actions: PhoneActions,
    conflicts: Int,
    onConflicts: () -> Unit,
    onOpen: (Quadrant) -> Unit,
    onAdd: () -> Unit,
    onMenu: () -> Unit,
) {
    val c = Tm.colors
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
            Header {
                // The brand lockup: mark, then the name over the running version.
                Row(Modifier.weight(1f), verticalAlignment = Alignment.Top) {
                    Image(
                        painterResource(R.drawable.todo_logo),
                        contentDescription = null,
                        modifier = Modifier.padding(top = 2.dp).size(24.dp).clip(RoundedCornerShape(5.6.dp)),
                    )
                    Spacer(Modifier.width(7.dp))
                    Column {
                        Text("To Do Matrix", color = c.text, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(actions.version, color = c.muted, fontFamily = Mono, fontSize = 10.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.05.em, maxLines = 1)
                    }
                }
                ModeBadge(actions.badge, "Switch: ${actions.switchLabel}", onClick = actions::switchMode)
                Spacer(Modifier.width(6.dp))
                RoundButton("⋯", "Backup and more", onClick = onMenu)
                Box(Modifier.padding(start = 4.dp).width(1.dp).height(36.dp).background(c.border))
                DevMark(onClick = actions::devFlash, modifier = Modifier.padding(start = 6.dp))
            }
            if (conflicts > 0) SyncNotice(conflicts, onConflicts)
            Matrix(state, onOpen, Modifier.weight(1f))
        }
        // .fab
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(18.dp)
                .size(54.dp)
                .clip(CircleShape)
                .background(c.text)
                .clickable(role = Role.Button, onClick = onAdd)
                .semantics { contentDescription = "Add task" },
            contentAlignment = Alignment.Center,
        ) {
            Text("+", color = c.bg, fontSize = 29.sp)
        }
    }
}

/**
 * `.syncnotice`: above the matrix while a task changed here and on another
 * device waits for a pick — asked of whoever opens the app next, not of
 * whoever looks in the menu.
 */
@Composable
private fun SyncNotice(count: Int, onOpen: () -> Unit) {
    val c = Tm.colors
    val shape = RoundedCornerShape(Radius)
    Text(
        SyncWords.noticeText(count),
        color = c.text,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(shape)
            .background(c.surface)
            .border(1.5.dp, c.danger.copy(alpha = 0.55f), shape)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 11.dp),
    )
}

/** `.app__header`: one row with a hairline under it. */
@Composable
private fun Header(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val border = Tm.colors.border
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind { drawLine(border, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** Which mode this is, always on screen; tapping it is the one-tap switch. */
@Composable
fun ModeBadge(text: String, switchDescription: String, onClick: () -> Unit) {
    val c = Tm.colors
    val shape = RoundedCornerShape(999.dp)
    Row(
        Modifier
            .clip(shape)
            .border(1.dp, c.border, shape)
            .background(c.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { stateDescription = text; contentDescription = switchDescription }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(" ⇄", color = c.muted, fontSize = 12.sp)
    }
}

/** `.iconbtn` / `.focus__back`: a round bordered button holding one glyph. */
@Composable
private fun RoundButton(glyph: String, label: String, onClick: () -> Unit) {
    val c = Tm.colors
    Box(
        Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(c.surface)
            .border(1.dp, c.border, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, color = c.text, fontSize = if (glyph == "‹") 24.sp else 19.sp)
    }
}

/** `.matrix`: the axis labels and the four cards, urgent left, important on top. */
@Composable
private fun Matrix(state: State, onOpen: (Quadrant) -> Unit, modifier: Modifier) {
    val gap = 8.dp
    Column(modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(gap)) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            Spacer(Modifier.width(14.dp))
            for (label in listOf("Urgent", "Not urgent")) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { AxisLabel(label) }
            }
        }
        for (important in listOf(true, false)) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Box(Modifier.width(14.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    AxisLabel(if (important) "Important" else "Not important", Modifier.vertical())
                }
                for (q in Quadrant.entries.filter { it.important == important }) {
                    QuadrantCard(state, q, onOpen, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun QuadrantCard(state: State, q: Quadrant, onOpen: (Quadrant) -> Unit, modifier: Modifier) {
    val c = Tm.colors
    val accent = c.q(q)
    val open = Store.openTasks(state, q)
    val extra = open.size - PREVIEW_COUNT
    val shape = RoundedCornerShape(Radius)
    Column(
        modifier
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.border, shape)
            // border-top: 3px solid var(--q)
            .drawBehind { drawRect(accent, size = Size(size.width, 3.dp.toPx())) }
            .clickable(role = Role.Button) { onOpen(q) }
            .semantics { contentDescription = "${q.label}: ${open.size} open ${if (open.size == 1) "task" else "tasks"}" }
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(q.label, color = accent, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 1)
            CountPill(open.size, accent)
        }
        Text(q.hint, color = c.muted, fontSize = 11.5.sp, maxLines = 1)
        Column(Modifier.padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            for (t in open.take(PREVIEW_COUNT)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(5.6.dp).clip(CircleShape).background(accent.copy(alpha = 0.7f)))
                    Spacer(Modifier.width(8.dp))
                    Text(t.title, color = c.text, fontSize = 13.6.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (extra > 0) Text("+$extra more", color = c.muted, fontSize = 12.5.sp)
            if (open.isEmpty()) Text("Nothing here", color = c.muted, fontSize = 12.5.sp)
        }
    }
}

// ---------------------------------------------------------------------------
// Focus view: one quadrant, full screen, with a quick-add that files
// straight into it.

@Composable
private fun FocusScreen(state: State, q: Quadrant, book: TaskBook, onBack: () -> Unit, onSelect: (Task) -> Unit) {
    val c = Tm.colors
    val accent = c.q(q)
    val open = Store.openTasks(state, q)
    val done = Store.doneTasks(state, q)
    var showDone by rememberSaveable { mutableStateOf(false) }
    var title by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val submit = {
        if (Store.jsTrim(title).isNotEmpty()) {
            book.add(title, q)
            title = ""
            runCatching { focus.requestFocus() }
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Header {
            RoundButton("‹", "Back to matrix", onClick = onBack)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(q.label, color = accent, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                Text(q.describe, color = c.muted, fontSize = 11.5.sp)
            }
            CountPill(open.size, accent)
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (open.isEmpty() && done.isEmpty()) {
                item {
                    Text(
                        "No tasks yet. Add one below.",
                        color = c.muted,
                        modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
            items(open, key = { it.id }) { t -> TaskRow(t, accent, book, onSelect) }
            if (done.isNotEmpty()) {
                item(key = "done-bar") {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${if (showDone) "▾" else "▸"} Completed (${done.size})",
                            color = c.muted,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp,
                            modifier = Modifier
                                .weight(1f)
                                .clickable(role = Role.Button) { showDone = !showDone }
                                .semantics { stateDescription = if (showDone) "expanded" else "collapsed" }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                        )
                        if (showDone) {
                            Text(
                                "Clear",
                                color = c.danger,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp,
                                modifier = Modifier
                                    .clickable(role = Role.Button) { book.dispatch(Action.ClearDone(q)) }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                            )
                        }
                    }
                }
                if (showDone) {
                    items(done, key = { "done-" + it.id }) { t ->
                        Box(Modifier.alpha(0.75f)) { TaskRow(t, accent, book, onSelect) }
                    }
                }
            }
        }
        // .quickadd, pinned under the list.
        val border = c.border
        Row(
            Modifier
                .fillMaxWidth()
                .drawBehind { drawLine(border, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TmInput(
                title,
                { title = it },
                placeholder = "Add to ${q.label}…",
                modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "New task in ${q.label}" },
                onDone = submit,
            )
            val enabled = Store.jsTrim(title).isNotEmpty()
            Box(
                Modifier
                    .alpha(if (enabled) 1f else 0.45f)
                    .clip(RoundedCornerShape(Radius))
                    .background(accent)
                    .clickable(enabled = enabled, role = Role.Button, onClick = submit)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
            ) {
                Text("Add", color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }
    }
}

@Composable
private fun TaskRow(task: Task, accent: androidx.compose.ui.graphics.Color, book: TaskBook, onSelect: (Task) -> Unit) {
    val c = Tm.colors
    val shape = RoundedCornerShape(Radius)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.border, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(48.dp)
                .height(48.dp)
                .clickable(role = Role.Checkbox) { book.toggle(task.id) }
                .semantics {
                    contentDescription = "${if (task.done) "Reopen" else "Complete"} ${task.title}"
                    stateDescription = if (task.done) "checked" else "not checked"
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(21.6.dp)
                    .clip(CircleShape)
                    .background(if (task.done) accent.copy(alpha = 0.2f) else androidx.compose.ui.graphics.Color.Transparent)
                    .border(2.dp, accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (task.done) Text("✓", color = accent, fontSize = 13.sp)
            }
        }
        Text(
            task.title,
            color = if (task.done) c.muted else c.text,
            textDecoration = if (task.done) TextDecoration.LineThrough else null,
            fontSize = 15.sp,
            modifier = Modifier
                .weight(1f)
                .clickable(role = Role.Button) { onSelect(task) }
                .semantics { contentDescription = "Edit ${task.title}" }
                .padding(top = 13.dp, bottom = 13.dp, end = 13.dp),
        )
    }
}
