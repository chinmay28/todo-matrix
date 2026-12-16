package io.github.chinmay28.todomatrix.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.clickable
import io.github.chinmay28.todomatrix.R
import io.github.chinmay28.todomatrix.ServerWeb

/**
 * The server mode: a thin bar that always says which server this is, with
 * the one-tap switch to the phone and a menu, over the server's page. While
 * none of the servers answers ([noneReachable]) a line under the bar says
 * so, with Retry; the page stays usable under it (it works from this
 * phone's storage). A page that did not load at all is covered by the
 * cannot-reach screen, as before.
 */
@Composable
fun ServerScreen(
    web: ServerWeb,
    badge: String,
    switchLabel: String,
    failed: String?,
    noneReachable: Boolean,
    onRetry: () -> Unit,
    onSwitch: () -> Unit,
    onChangeServer: () -> Unit,
    onAbout: () -> Unit,
) {
    val c = Tm.colors
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        val border = c.border
        Row(
            Modifier
                .fillMaxWidth()
                .background(c.bg)
                .drawBehind { drawLine(border, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (failed == null && !noneReachable) c.schedule else c.danger))
            Spacer(Modifier.width(8.dp))
            Text(
                badge,
                fontFamily = Mono,
                fontSize = 12.sp,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { contentDescription = "Server: $badge" },
            )
            Text(
                "$switchLabel ⇄",
                color = c.text,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(role = Role.Button, onClick = onSwitch)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
            Box {
                Text(
                    "⋮",
                    color = c.text,
                    fontSize = 18.sp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { menu = true }
                        .semantics { contentDescription = "More" }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Reload") }, onClick = { menu = false; onRetry() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.servers_menu)) }, onClick = { menu = false; onChangeServer() })
                    DropdownMenuItem(text = { Text(switchLabel) }, onClick = { menu = false; onSwitch() })
                    DropdownMenuItem(text = { Text("About this app") }, onClick = { menu = false; onAbout() })
                }
            }
        }
        if (noneReachable && failed == null) {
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
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(factory = { web.detached() }, modifier = Modifier.fillMaxSize())
            if (failed != null) Unreachable(badge, failed, onRetry = onRetry, onChangeServer = onChangeServer, onSwitch = onSwitch, switchLabel = switchLabel)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Unreachable(badge: String, why: String, onRetry: () -> Unit, onChangeServer: () -> Unit, onSwitch: () -> Unit, switchLabel: String) {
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
        }
    }
}
