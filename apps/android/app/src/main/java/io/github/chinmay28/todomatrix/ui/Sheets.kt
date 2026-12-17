package io.github.chinmay28.todomatrix.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.chinmay28.todomatrix.R
import io.github.chinmay28.todomatrix.SyncRunner
import io.github.chinmay28.todomatrix.core.Action
import io.github.chinmay28.todomatrix.core.Backup
import io.github.chinmay28.todomatrix.core.Conflict
import io.github.chinmay28.todomatrix.core.Quadrant
import io.github.chinmay28.todomatrix.core.State
import io.github.chinmay28.todomatrix.core.Store
import io.github.chinmay28.todomatrix.core.SyncWords
import io.github.chinmay28.todomatrix.core.Task
import io.github.chinmay28.todomatrix.core.TaskBook

/** `.sheet`: a bottom sheet on the surface colour, with the web's rounded top; it scrolls when it is taller than the screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onClose: () -> Unit, label: String, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Tm.colors.surface,
        shape = RoundedCornerShape(topStart = Radius, topEnd = Radius),
        modifier = Modifier.semantics { contentDescription = label },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp),
            content = content,
        )
    }
}

@Composable
private fun Actions(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

/**
 * Global add: name the task, then answer the only two questions the matrix
 * asks. The resulting quadrant is spelled out live; with nothing pre-set it
 * starts at *important, not urgent* — Schedule — as the web app's does.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddSheet(initialQuadrant: Quadrant?, initialTitle: String, onClose: () -> Unit, onAdd: (String, Quadrant) -> Unit) {
    val c = Tm.colors
    var title by rememberSaveable { mutableStateOf(initialTitle) }
    var important by rememberSaveable { mutableStateOf(initialQuadrant?.important ?: true) }
    var urgent by rememberSaveable { mutableStateOf(initialQuadrant?.urgent ?: false) }
    val q = Quadrant.forAnswers(important, urgent)
    val ok = Store.jsTrim(title).isNotEmpty()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val submit = { if (ok) onAdd(title, q) }
    Sheet(onClose, "Add task") {
        TmInput(
            title,
            { title = it },
            placeholder = "What needs doing?",
            modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Task title" },
            onDone = submit,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Toggle("Important", important) { important = !important }
            Toggle("Urgent", urgent) { urgent = !urgent }
        }
        Text(
            buildAnnotatedString {
                append("→ ")
                withStyle(SpanStyle(color = c.q(q), fontWeight = FontWeight.Bold)) { append(q.label) }
                append(" · ${q.hint.lowercase()}")
            },
            color = c.muted,
            fontSize = 14.5.sp,
        )
        Actions {
            Spacer(Modifier.weight(1f))
            TmButton("Cancel", onClick = onClose)
            TmButton("Add task", ButtonKind.PRIMARY, enabled = ok, onClick = submit)
        }
    }
}

@Composable
private fun Toggle(text: String, on: Boolean, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Box(Modifier.semantics { stateDescription = if (on) "on" else "off" }) {
        Chip(text, on = on, role = Role.Switch, onClick = onClick)
    }
}

/** Tap a task → rename it, move it to another quadrant, or delete it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskSheet(task: Task, book: TaskBook, onClose: () -> Unit) {
    val c = Tm.colors
    var title by rememberSaveable(task.id) { mutableStateOf(task.title) }
    val done = {
        val t = Store.jsTrim(title)
        if (t.isNotEmpty() && t != task.title) book.dispatch(Action.Rename(task.id, title))
        onClose()
    }
    Sheet(onClose, "Task details") {
        TmInput(title, { title = it }, placeholder = "", modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Task title" }, onDone = done)
        SectionLabel("Move to")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (q in Quadrant.entries.filter { it != task.quadrant }) {
                Chip(q.label, accent = c.q(q)) {
                    book.dispatch(Action.Move(task.id, q))
                    onClose()
                }
            }
        }
        Actions {
            TmButton("Delete", ButtonKind.DANGER) {
                book.dispatch(Action.Remove(task.id))
                onClose()
            }
            Spacer(Modifier.weight(1f))
            TmButton("Done", ButtonKind.PRIMARY, onClick = done)
        }
    }
}

/**
 * The web app's ⋯ "Backup and more" — backup, then sync — plus where the
 * tasks are: the one-tap switch to the server mode and its address — and
 * the way into the app's Settings.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MenuSheet(
    state: State,
    actions: PhoneActions,
    sync: SyncRunner,
    serverAddress: String,
    onConflicts: () -> Unit,
    onClose: () -> Unit,
) {
    val c = Tm.colors
    val status = sync.status
    var message by remember { mutableStateOf<String?>(null) }
    val say: (String) -> Unit = { message = it }
    Sheet(onClose, "Backup and more") {
        SectionLabel("Backup")
        Text(
            "${SyncWords.whereText(status.label)} Export a backup to keep a copy or to move them; importing one adds its tasks to these.",
            color = c.muted,
            fontSize = 14.5.sp,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TmButton("Export tasks") { actions.exportTasks(say) }
            TmButton("Share…") { actions.shareTasks(say) }
            TmButton("Import tasks") { actions.importTasks(say) }
        }
        message?.let { Text(it, color = c.text, fontSize = 14.5.sp, modifier = Modifier.semantics { contentDescription = it }) }
        SyncSection(sync, serverAddress, onConflicts)
        SectionLabel("Where your tasks are")
        Text(
            "${actions.badge}: ${Backup.countLabel(state.tasks.size)}. A server's page keeps its own copy; switching never moves or deletes either, and the two hold the same tasks when both sync with the same server.",
            color = c.muted,
            fontSize = 14.5.sp,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TmButton(actions.switchLabel) {
                onClose()
                actions.switchMode()
            }
            TmButton(stringResource(R.string.servers_menu)) {
                onClose()
                actions.changeServer()
            }
        }
        Actions {
            TmButton("About this app") { actions.about() }
            TmButton(stringResource(R.string.settings_title)) {
                onClose()
                actions.settings()
            }
            Spacer(Modifier.weight(1f))
            TmButton("Done", ButtonKind.PRIMARY, onClick = onClose)
        }
    }
}

/**
 * The menu's Sync section (src/sync/ui.tsx `SyncSection`, in the same
 * words): where this phone is pointed at a server, and where it says how
 * that is going. Off until turned on here.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SyncSection(sync: SyncRunner, serverAddress: String, onConflicts: () -> Unit) {
    val c = Tm.colors
    val status = sync.status
    var address by rememberSaveable { mutableStateOf(status.address.ifBlank { serverAddress }) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val choose: @Composable () -> Unit = {
        if (status.conflicts.isNotEmpty()) TmButton("Choose which to keep (${status.conflicts.size})", onClick = onConflicts)
    }
    SectionLabel("Sync")
    if (status.enabled) {
        val ago = status.lastSyncAt?.let { (System.currentTimeMillis() - it).coerceAtLeast(0L) }
        Text(
            "${SyncWords.statusText(ago, status.syncing)} Each device keeps working by itself when it cannot reach ${status.label}, and catches up when it can.",
            color = c.muted,
            fontSize = 14.5.sp,
        )
        // Failover (SyncRunner): where sync is now, or where it would go.
        val fallback = status.fallback
        if (fallback != null) {
            Text(stringResource(R.string.sync_fallback, fallback, status.label ?: ""), color = c.text, fontSize = 14.5.sp)
        } else if (status.spares > 0) {
            Text(pluralStringResource(R.plurals.sync_spares, status.spares, status.label ?: "", status.spares), color = c.muted, fontSize = 14.5.sp)
        }
        val failure = status.failure
        if (failure != null && !status.syncing) {
            Text(SyncWords.failureText(failure, status.label ?: ""), color = c.danger, fontSize = 14.5.sp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TmButton("Sync now", enabled = !status.syncing) { sync.syncNow() }
            TmButton("Turn off sync") { sync.disable() }
            choose()
        }
    } else {
        val enable = {
            if (!busy && address.isNotBlank()) {
                busy = true
                error = null
                sync.enable(address) { why ->
                    busy = false
                    error = why
                }
            }
        }
        Text(SyncWords.offerText(), color = c.muted, fontSize = 14.5.sp)
        TmInput(
            address,
            { address = it },
            placeholder = "Server address: pi.local:8688",
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Sync server address" },
            keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            onDone = enable,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TmButton(if (busy) "Syncing…" else "Sync with it", enabled = !busy && address.isNotBlank(), onClick = enable)
            choose()
        }
        error?.let { Text(it, color = c.danger, fontSize = 14.5.sp) }
    }
}

/**
 * The question a conflict asks (src/sync/ui.tsx `ConflictSheet`, in the same
 * words): this task was changed in two places while they were apart — which
 * one is right? Each version is shown as it reads, side by side, with its own
 * button; nothing is chosen for the person.
 */
@Composable
fun ConflictSheet(conflicts: List<Conflict>, onKeep: (String, Task?) -> Unit, onClose: () -> Unit) {
    val c = Tm.colors
    val shape = RoundedCornerShape(Radius)
    Sheet(onClose, "Which one is right?") {
        SectionLabel("Which one is right?")
        if (conflicts.isEmpty()) Text("Nothing is waiting to be chosen.", color = c.muted, fontSize = 14.5.sp)
        for (conflict in conflicts) {
            androidx.compose.runtime.key(conflict.id) {
                Text(SyncWords.conflictWhat(conflict.versions), color = c.muted, fontSize = 14.5.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    conflict.versions.forEachIndexed { i, version ->
                        val where = SyncWords.versionLabel(i)
                        val what = SyncWords.versionTitle(version)
                        val keep = SyncWords.keepLabel(version)
                        Column(
                            Modifier.weight(1f).border(1.dp, c.border, shape).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(where.uppercase(), color = c.muted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            Text(what, color = if (version == null) c.muted else c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            if (version != null) {
                                Text(SyncWords.versionDetail(version), color = c.q(version.quadrant), fontSize = 13.sp)
                            }
                            androidx.compose.foundation.layout.Box(Modifier.semantics { contentDescription = "$keep: $where, $what" }) {
                                TmButton(keep) { onKeep(conflict.id, version) }
                            }
                        }
                    }
                }
            }
        }
        Actions {
            Spacer(Modifier.weight(1f))
            TmButton(if (conflicts.isEmpty()) "Done" else "Later", ButtonKind.PRIMARY, onClick = onClose)
        }
    }
}
