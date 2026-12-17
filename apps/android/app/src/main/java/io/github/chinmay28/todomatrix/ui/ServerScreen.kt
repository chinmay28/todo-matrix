package io.github.chinmay28.todomatrix.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.clickable
import io.github.chinmay28.todomatrix.R
import io.github.chinmay28.todomatrix.ServerWeb

/**
 * The server mode: the server's page, filling the screen. Nothing of the
 * app's sits above it — which server this is, the switch to the phone and
 * the servers are in Settings ([SettingsScreen]), which the page opens from
 * its own ⋯ → App settings. A page that offers no such entry (an older
 * server) gets a small Settings button over it instead ([fallback], decided
 * by Modes.settingsFallback), at the top centre: the page's header has its
 * brand on the left and ⋯ on the right, its + at the bottom end.
 *
 * While none of the servers answers ([noneReachable]) a slim line above the
 * page says so, with Retry; it is there only while that holds, and the page
 * stays usable under it (it works from this phone's storage). A page that
 * did not load at all is covered by the cannot-reach screen, as before.
 */
@Composable
fun ServerScreen(
    web: ServerWeb,
    badge: String,
    switchLabel: String,
    failed: String?,
    noneReachable: Boolean,
    fallback: Boolean,
    onRetry: () -> Unit,
    onSwitch: () -> Unit,
    onChangeServer: () -> Unit,
    onSettings: () -> Unit,
) {
    val c = Tm.colors
    Column(Modifier.fillMaxSize()) {
        if (noneReachable && failed == null) NoneReachable(onRetry)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(factory = { web.detached() }, modifier = Modifier.fillMaxSize())
            if (failed != null) {
                Unreachable(badge, failed, onRetry = onRetry, onChangeServer = onChangeServer, onSwitch = onSwitch, switchLabel = switchLabel, onSettings = onSettings)
            } else if (fallback) {
                val label = stringResource(R.string.settings_open)
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(c.surface.copy(alpha = 0.82f))
                        .border(1.dp, c.border, CircleShape)
                        .clickable(role = Role.Button, onClick = onSettings)
                        .semantics { contentDescription = label },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_settings), contentDescription = null, tint = c.muted, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/** The line that says none of the servers answers, with Retry — only while that holds. */
@Composable
fun NoneReachable(onRetry: () -> Unit) {
    val c = Tm.colors
    Row(
        Modifier.fillMaxWidth().background(c.surface).padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.none_reachable), color = c.danger, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(
            stringResource(R.string.retry),
            color = c.text,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(role = Role.Button, onClick = onRetry)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Unreachable(badge: String, why: String, onRetry: () -> Unit, onChangeServer: () -> Unit, onSwitch: () -> Unit, switchLabel: String, onSettings: () -> Unit) {
    val c = Tm.colors
    Column(
        Modifier.fillMaxSize().background(c.bg).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(painterResource(R.drawable.todo_logo), contentDescription = null, modifier = Modifier.size(72.dp).clip(RoundedCornerShape(16.dp)))
        Text("Could not reach $badge.", color = c.text, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
        Text(why, color = c.muted, fontFamily = Mono, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        FlowRow(
            Modifier.padding(top = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TmButton("Retry", ButtonKind.PRIMARY, onClick = onRetry)
            TmButton(stringResource(R.string.servers_menu), onClick = onChangeServer)
            TmButton(switchLabel, onClick = onSwitch)
            TmButton(stringResource(R.string.settings_title), onClick = onSettings)
        }
    }
}
