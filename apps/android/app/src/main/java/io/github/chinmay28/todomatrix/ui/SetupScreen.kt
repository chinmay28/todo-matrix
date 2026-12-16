package io.github.chinmay28.todomatrix.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.chinmay28.todomatrix.R
import io.github.chinmay28.todomatrix.core.AppMode

/**
 * The first screen, as SAND Vault's: where are your tasks? Two cards —
 * Connect to a server, Run on this phone — and Continue, which stays
 * disabled until one is chosen (and, for a server, an address typed).
 *
 * Reached again from either mode's switch when no server is set yet, or to
 * change it; then [onBack] returns to the mode it came from, unchanged.
 */
@Composable
fun SetupScreen(
    version: String,
    preselect: AppMode?,
    address: String,
    /** Returns the reason an address was refused, or null when it was taken. */
    onConnect: (String) -> String?,
    onPhone: () -> Unit,
    onBack: (() -> Unit)?,
    onDevFlash: () -> Unit,
) {
    val c = Tm.colors
    var mode by rememberSaveable { mutableStateOf(preselect) }
    var typed by rememberSaveable { mutableStateOf(address) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    if (onBack != null) BackHandler(onBack = onBack)
    val go = {
        when (mode) {
            AppMode.SERVER -> error = onConnect(typed)
            AppMode.PHONE -> onPhone()
            null -> Unit
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(c.bg)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Image(
            painterResource(R.drawable.todo_logo),
            contentDescription = null,
            modifier = Modifier.padding(top = 12.dp).size(56.dp).clip(RoundedCornerShape(12.dp)).align(Alignment.CenterHorizontally),
        )
        Text(
            "To Do Matrix",
            fontFamily = Mono,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            color = c.text,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        )
        Text(
            "DO · SCHEDULE · DELEGATE · LATER",
            fontFamily = Mono,
            fontSize = 11.sp,
            letterSpacing = 0.2.em,
            color = c.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Where are your tasks? You can change this later in the app's menu.",
            color = c.muted,
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 20.dp, bottom = 12.dp),
        )
        ModeCard(
            title = "Connect to a server",
            body = "Your To Do Matrix is self-hosted on another machine — a Raspberry Pi, a desktop, a server. This phone opens it, like a browser would. That page keeps its tasks in this phone's copy of it, and can sync them with the server from its menu.",
            selected = mode == AppMode.SERVER,
            onClick = { mode = AppMode.SERVER },
        ) {
            if (mode == AppMode.SERVER) {
                Spacer(Modifier.height(12.dp))
                TmInput(
                    typed,
                    {
                        typed = it
                        error = null
                    },
                    placeholder = "Server address",
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Server address" },
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                    onDone = go,
                )
                Text(
                    error ?: "e.g. 192.168.1.20 (port 8688 is assumed) or https://todo.example.com",
                    color = if (error != null) c.danger else c.muted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        ModeCard(
            title = "Run on this phone",
            body = "The matrix as an app of its own, with your tasks kept on this phone — no server, no network. Backups are the same file the web app's ⋯ menu makes, so tasks move both ways.",
            selected = mode == AppMode.PHONE,
            onClick = { mode = AppMode.PHONE },
        )
        Spacer(Modifier.height(20.dp))
        TmButton(
            "Continue",
            ButtonKind.PRIMARY,
            enabled = mode == AppMode.PHONE || (mode == AppMode.SERVER && typed.isNotBlank()),
            modifier = Modifier.fillMaxWidth(),
            onClick = go,
        )
        Text(
            "Version $version",
            fontFamily = Mono,
            fontSize = 11.sp,
            color = c.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        )
        Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
            DevMark(onClick = onDevFlash)
        }
    }
}

/** SAND Vault's outlined, checkable card. */
@Composable
private fun ModeCard(title: String, body: String, selected: Boolean, onClick: () -> Unit, extra: @Composable () -> Unit = {}) {
    val c = Tm.colors
    val shape = RoundedCornerShape(Radius)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) c.text.copy(alpha = 0.05f) else c.surface)
            .border(BorderStroke(if (selected) 2.dp else 1.dp, if (selected) c.text else c.border), shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        Text((if (selected) "● " else "○ ") + title, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = c.text)
        Text(body, color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        extra()
    }
}
