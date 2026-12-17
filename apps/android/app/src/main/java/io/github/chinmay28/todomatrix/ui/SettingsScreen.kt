package io.github.chinmay28.todomatrix.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.chinmay28.todomatrix.R

/** What the Settings screen shows and asks of the activity. */
interface SettingsActions {
    /** Modes.where: "On this phone" / "Connected to NAS (nas.local:9000)". */
    val where: String

    /** The server in use's address, in the server mode; null on the phone. */
    val serverAddress: String?

    /** Modes.switchLabel: the one-tap switch's words, as everywhere else. */
    val switchLabel: String

    /** None of the servers answers (the server mode, with somewhere to fail over to). */
    val noneReachable: Boolean
    val historyCount: Int
    val version: String

    /** The one-tap switch (Modes.switchTo); Settings closes and the new mode shows. */
    fun switchMode()
    fun servers()
    fun history()

    /** The server mode only: reload its page (and probe the servers again). */
    fun reload()
    fun about()
    fun back()
}

/**
 * The app's Settings. Its first section is what the strip above a server's
 * page used to say and do: where the tasks are (this phone, or the server in
 * use), the one-tap switch in the same words, and next to it Servers… and
 * Failover history. Then what the server bar's ⋮ menu held (Reload) and
 * About. Reached from the phone mode's ⋯ sheet, the launcher's *Settings*
 * shortcut, a server's page (⋯ → App settings) or the small button over a
 * page that has no such entry; Back returns to the mode in use.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(actions: SettingsActions) {
    val c = Tm.colors
    BackHandler(onBack = actions::back)
    Column(
        Modifier.fillMaxSize().background(c.bg).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TopBar(stringResource(R.string.settings_title), actions::back)

        SectionLabel(stringResource(R.string.settings_where))
        Text(
            actions.where,
            color = c.text,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            modifier = Modifier.semantics { heading() },
        )
        actions.serverAddress?.let { Text(it, color = c.muted, fontFamily = Mono, fontSize = 12.sp) }
        Text(
            stringResource(if (actions.serverAddress == null) R.string.settings_where_phone else R.string.settings_where_server),
            color = c.muted,
            fontSize = 14.sp,
        )
        if (actions.noneReachable) NoneReachable(actions::reload)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TmButton("${actions.switchLabel} ⇄", ButtonKind.PRIMARY, onClick = actions::switchMode)
            TmButton(stringResource(R.string.servers_menu), onClick = actions::servers)
            TmButton(
                if (actions.historyCount > 0) stringResource(R.string.servers_history_count, actions.historyCount) else stringResource(R.string.servers_history),
                onClick = actions::history,
            )
        }
        Text(stringResource(R.string.settings_servers_note), color = c.muted, fontSize = 13.sp)
        if (actions.serverAddress != null) {
            TmButton(stringResource(R.string.settings_reload), onClick = actions::reload)
        }

        SectionLabel(stringResource(R.string.settings_about))
        Text(stringResource(R.string.settings_version, actions.version), color = c.muted, fontFamily = Mono, fontSize = 12.sp)
        TmButton(stringResource(R.string.settings_about_open), modifier = Modifier.padding(bottom = 24.dp), onClick = actions::about)
    }
}
