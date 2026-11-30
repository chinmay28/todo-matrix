package io.github.chinmay28.todomatrix.ui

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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.chinmay28.todomatrix.core.Action
import io.github.chinmay28.todomatrix.core.Backup
import io.github.chinmay28.todomatrix.core.Quadrant
import io.github.chinmay28.todomatrix.core.State
import io.github.chinmay28.todomatrix.core.Store
import io.github.chinmay28.todomatrix.core.Task
import io.github.chinmay28.todomatrix.core.TaskBook

/** `.sheet`: a bottom sheet on the surface colour, with the web's rounded top. */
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
            Modifier.fillMaxWidth().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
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
 * The web app's ⋯ "Backup and more", plus where the tasks are: the
 * one-tap switch to the server mode and its address.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MenuSheet(state: State, actions: PhoneActions, onClose: () -> Unit) {
    val c = Tm.colors
    var message by remember { mutableStateOf<String?>(null) }
    val say: (String) -> Unit = { message = it }
    Sheet(onClose, "Backup and more") {
        SectionLabel("Backup")
        Text(
            "Your tasks are kept only on this phone. Export a backup to keep a copy or to move them; importing one adds its tasks to these.",
            color = c.muted,
            fontSize = 14.5.sp,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TmButton("Export tasks") { actions.exportTasks(say) }
            TmButton("Share…") { actions.shareTasks(say) }
            TmButton("Import tasks") { actions.importTasks(say) }
        }
        message?.let { Text(it, color = c.text, fontSize = 14.5.sp, modifier = Modifier.semantics { contentDescription = it }) }
        SectionLabel("Where your tasks are")
        Text(
            "${actions.badge}: ${Backup.countLabel(state.tasks.size)}. A server's page keeps its own tasks; switching never moves or deletes either.",
            color = c.muted,
            fontSize = 14.5.sp,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TmButton(actions.switchLabel) {
                onClose()
                actions.switchMode()
            }
            TmButton("Change server…") {
                onClose()
                actions.changeServer()
            }
        }
        Actions {
            TmButton("About this app") { actions.about() }
            Spacer(Modifier.weight(1f))
            TmButton("Done", ButtonKind.PRIMARY, onClick = onClose)
        }
    }
}
