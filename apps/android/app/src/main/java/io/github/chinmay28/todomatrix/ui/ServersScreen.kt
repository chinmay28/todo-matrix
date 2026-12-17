package io.github.chinmay28.todomatrix.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.chinmay28.todomatrix.R
import io.github.chinmay28.todomatrix.core.FailoverEvent
import io.github.chinmay28.todomatrix.core.FailoverKind
import io.github.chinmay28.todomatrix.core.ServerEntry
import io.github.chinmay28.todomatrix.core.ServerList
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** What the Servers screen asks of the activity. Each change that can be refused returns why, or null. */
interface ServerListActions {
    fun add(address: String, name: String): String?
    fun edit(index: Int, address: String, name: String): String?
    fun remove(index: Int): String?
    fun move(index: Int, by: Int)
    fun use(index: Int)
    fun usePhone()
    fun history()
    fun back()
}

/**
 * "Servers…": the servers of Connect to a server, in failover order —
 * add, edit, remove, move up and down, use one now — and the way to the
 * failover history. [serverMode] is true while the server mode is in use:
 * then the last server cannot be removed (the way out is the phone mode),
 * and the one in use needs no Use button.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServersScreen(servers: ServerList, serverMode: Boolean, historyCount: Int, actions: ServerListActions) {
    val c = Tm.colors
    BackHandler(onBack = actions::back)
    var editing by rememberSaveable { mutableIntStateOf(-1) }
    var rowError by remember { mutableStateOf<Pair<Int, String>?>(null) }
    LazyColumn(
        Modifier.fillMaxSize().background(c.bg).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { TopBar(stringResource(R.string.servers_title), actions::back) }
        item { Text(stringResource(R.string.servers_intro), color = c.muted, fontSize = 14.sp) }
        if (servers.isEmpty()) item { Text(stringResource(R.string.servers_empty), color = c.text, fontSize = 14.5.sp) }
        itemsIndexed(servers.entries, key = { _, e -> e.address }) { i, entry ->
            ServerCard(
                entry = entry,
                inUse = i == servers.activeIndex,
                canUse = i != servers.activeIndex || !serverMode,
                first = i == 0,
                last = i == servers.size - 1,
                editing = editing == i,
                error = rowError?.takeIf { it.first == i }?.second,
                onEdit = {
                    editing = i
                    rowError = null
                },
                onCancel = { editing = -1 },
                onSave = { address, name ->
                    val why = actions.edit(i, address, name)
                    if (why == null) editing = -1 else rowError = i to why
                },
                onRemove = {
                    val why = actions.remove(i)
                    rowError = why?.let { i to it }
                    if (why == null) editing = -1
                },
                onUp = { actions.move(i, -1) },
                onDown = { actions.move(i, +1) },
                onUse = { actions.use(i) },
            )
            if (serverMode && servers.size == 1 && rowError?.first == i) {
                TmButton(stringResource(R.string.servers_use_phone), modifier = Modifier.padding(top = 8.dp), onClick = actions::usePhone)
            }
        }
        item { AddServer(actions::add) }
        item {
            TmButton(
                if (historyCount > 0) stringResource(R.string.servers_history_count, historyCount) else stringResource(R.string.servers_history),
                modifier = Modifier.fillMaxWidth(),
                onClick = actions::history,
            )
        }
        item { Text(stringResource(R.string.servers_pages), color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 24.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ServerCard(
    entry: ServerEntry,
    inUse: Boolean,
    canUse: Boolean,
    first: Boolean,
    last: Boolean,
    editing: Boolean,
    error: String?,
    onEdit: () -> Unit,
    onCancel: () -> Unit,
    onSave: (String, String) -> Unit,
    onRemove: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onUse: () -> Unit,
) {
    val c = Tm.colors
    val shape = RoundedCornerShape(Radius)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .border(if (inUse) 2.dp else 1.dp, if (inUse) c.text else c.border, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (editing) {
            var address by rememberSaveable(entry.address) { mutableStateOf(entry.address) }
            var name by rememberSaveable(entry.address) { mutableStateOf(entry.name) }
            AddressFields(address, { address = it }, name, { name = it }, onDone = { onSave(address, name) })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TmButton(stringResource(R.string.servers_save), ButtonKind.PRIMARY, enabled = address.isNotBlank()) { onSave(address, name) }
                TmButton(stringResource(R.string.servers_cancel), onClick = onCancel)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(entry.label, color = c.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    if (entry.name.isNotBlank()) Text(entry.origin.label, color = c.muted, fontFamily = Mono, fontSize = 12.sp)
                }
                if (inUse) {
                    Text(
                        stringResource(R.string.servers_in_use),
                        color = c.bg,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(c.text).padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canUse) SmallButton(stringResource(R.string.servers_use), stringResource(R.string.servers_use), onUse)
                if (!first) SmallButton("↑", stringResource(R.string.servers_up), onUp)
                if (!last) SmallButton("↓", stringResource(R.string.servers_down), onDown)
                SmallButton(stringResource(R.string.servers_edit), stringResource(R.string.servers_edit), onEdit)
                SmallButton(stringResource(R.string.servers_remove), stringResource(R.string.servers_remove), onRemove, danger = true)
            }
        }
        error?.let { Text(it, color = c.danger, fontSize = 13.sp) }
    }
}

@Composable
private fun AddServer(onAdd: (String, String) -> String?) {
    val c = Tm.colors
    var address by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val add = {
        if (address.isNotBlank()) {
            error = onAdd(address, name)
            if (error == null) {
                address = ""
                name = ""
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
        SectionLabel(stringResource(R.string.servers_add_title))
        AddressFields(
            address,
            {
                address = it
                error = null
            },
            name,
            { name = it },
            onDone = add,
        )
        Text(error ?: stringResource(R.string.servers_address_hint), color = if (error != null) c.danger else c.muted, fontSize = 12.sp)
        TmButton(stringResource(R.string.servers_add), ButtonKind.PRIMARY, enabled = address.isNotBlank(), onClick = add)
    }
}

@Composable
private fun AddressFields(address: String, onAddress: (String) -> Unit, name: String, onName: (String) -> Unit, onDone: () -> Unit) {
    val addressLabel = stringResource(R.string.servers_address)
    val nameLabel = stringResource(R.string.servers_name)
    TmInput(
        address,
        onAddress,
        placeholder = addressLabel,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = addressLabel },
        keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
    )
    TmInput(
        name,
        onName,
        placeholder = nameLabel,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = nameLabel },
        keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        onDone = onDone,
    )
}

@Composable
private fun SmallButton(text: String, label: String, onClick: () -> Unit, danger: Boolean = false) {
    val c = Tm.colors
    val shape = RoundedCornerShape(999.dp)
    Text(
        text,
        color = if (danger) c.danger else c.text,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        modifier = Modifier
            .clip(shape)
            .border(1.dp, if (danger) c.danger.copy(alpha = 0.45f) else c.border, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

/** A screen's top row: back, and the title, with a hairline under it. */
@Composable
internal fun TopBar(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}) {
    val c = Tm.colors
    val border = c.border
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind { drawLine(border, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val back = stringResource(R.string.back)
        Text(
            "‹",
            color = c.text,
            fontSize = 26.sp,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onBack)
                .semantics { contentDescription = back }
                .padding(horizontal = 12.dp, vertical = 0.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(title, color = c.text, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
        action()
    }
}

/**
 * "Failover history": the journal, newest first — when (in this phone's
 * locale and zone), what happened, and why — with Clear.
 */
@Composable
fun HistoryScreen(events: List<FailoverEvent>, onClear: () -> Unit, onBack: () -> Unit) {
    val c = Tm.colors
    BackHandler(onBack = onBack)
    val format = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withLocale(Locale.getDefault()).withZone(ZoneId.systemDefault()) }
    LazyColumn(
        Modifier.fillMaxSize().background(c.bg).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            TopBar(stringResource(R.string.history_title), onBack) {
                if (events.isNotEmpty()) SmallButton(stringResource(R.string.history_clear), stringResource(R.string.history_clear), onClear, danger = true)
            }
        }
        item { Text(stringResource(R.string.history_intro), color = c.muted, fontSize = 14.sp) }
        if (events.isEmpty()) item { Text(stringResource(R.string.history_empty), color = c.text, fontSize = 14.5.sp) }
        itemsIndexed(events) { _, e ->
            val shape = RoundedCornerShape(Radius)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(c.surface)
                    .border(1.dp, if (e.kind == FailoverKind.NONE_REACHABLE) c.danger.copy(alpha = 0.55f) else c.border, shape)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    format.format(Instant.ofEpochMilli(e.at)) + " · " + stringResource(
                        if (e.kind == FailoverKind.FAILOVER) R.string.history_kind_failover else R.string.history_kind_none,
                    ),
                    color = c.muted,
                    fontFamily = Mono,
                    fontSize = 12.sp,
                )
                Text(e.notice, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(e.detail, color = c.muted, fontSize = 13.sp)
            }
        }
        item { Spacer(Modifier.padding(bottom = 24.dp)) }
    }
}
