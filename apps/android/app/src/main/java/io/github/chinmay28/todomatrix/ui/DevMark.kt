package io.github.chinmay28.todomatrix.ui

import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.chinmay28.todomatrix.R
import io.github.chinmay28.todomatrix.core.DevFlash

/** `.devmark`: the 36dp developer badge in a 44dp target. Tap: the full-screen flash. */
@Composable
fun DevMark(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Tm.colors
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Show the developer badge" },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(R.drawable.dev_badge),
            contentDescription = null,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color(0xFF101010))
                .border(1.dp, c.border, CircleShape)
                .alpha(0.85f),
        )
    }
}

/**
 * The badge thrown up full screen for three seconds — the same timeline as
 * the web app's and AboutActivity's ([DevFlash]), on its own frame clock so
 * the system animation scale neither stretches nor skips it. A tap ends it.
 */
@Composable
fun DevFlashOverlay(onDone: () -> Unit) {
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    var veil by remember { mutableFloatStateOf(0f) }
    var scale by remember { mutableFloatStateOf(DevFlash.badgeScale(0f)) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) {
            val t = (withFrameMillis { it } - start).toFloat() / DevFlash.DURATION_MS
            if (t >= 1f) break
            veil = DevFlash.veilAlpha(t)
            scale = if (reduceMotion) 1f else DevFlash.badgeScale(t)
        }
        onDone()
    }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .alpha(veil)
            .background(Color(0xC70A0E17))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDone),
        contentAlignment = Alignment.Center,
    ) {
        val side = DevFlash.badgeSize(minOf(maxWidth.value, maxHeight.value)).dp
        Column(
            Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Image(
                painterResource(R.drawable.dev_badge_full),
                contentDescription = "Built by CM Hegday — 0x434d",
                modifier = Modifier.size(side).clip(CircleShape),
            )
            Text("github.com/chinmay28", fontFamily = Mono, fontSize = 16.sp, letterSpacing = 0.08.em, color = Color(0xD9E4E7EC))
        }
    }
}
