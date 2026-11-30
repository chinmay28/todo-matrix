package io.github.chinmay28.todomatrix.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** `.quadrant__count`: the count in a pill of its quadrant's colour. */
@Composable
fun CountPill(n: Int, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .defaultMinSize(minWidth = 26.dp, minHeight = 26.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("$n", color = color, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
    }
}

/** `.chip` (and `.chip--on`; the move chips take their destination's colour). */
@Composable
fun Chip(text: String, on: Boolean = false, accent: Color? = null, role: Role = Role.Button, onClick: () -> Unit) {
    val c = Tm.colors
    val shape = RoundedCornerShape(999.dp)
    val border = when {
        on -> c.text
        accent != null -> accent.copy(alpha = 0.55f)
        else -> c.border
    }
    Box(
        Modifier
            .clip(shape)
            .background(if (on) c.text else c.surface)
            .border(BorderStroke(1.5.dp, border), shape)
            .clickable(role = role, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Text(text, color = if (on) c.bg else accent ?: c.text, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
    }
}

enum class ButtonKind { PLAIN, PRIMARY, DANGER }

/** `.btn`, `.btn--primary`, `.btn--danger`. */
@Composable
fun TmButton(text: String, kind: ButtonKind = ButtonKind.PLAIN, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Tm.colors
    val shape = RoundedCornerShape(Radius)
    val (bg, fg, border) = when (kind) {
        ButtonKind.PLAIN -> Triple(c.surface, c.text, c.border)
        ButtonKind.PRIMARY -> Triple(c.text, c.bg, c.text)
        ButtonKind.DANGER -> Triple(c.surface, c.danger, c.danger.copy(alpha = 0.45f))
    }
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 19.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}

/** `.quickadd__input` / `.addsheet__input`: a one-line field with a placeholder. */
@Composable
fun TmInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
    onDone: () -> Unit = {},
) {
    val c = Tm.colors
    val shape = RoundedCornerShape(Radius)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(color = c.text, fontSize = 16.sp),
        cursorBrush = SolidColor(c.text),
        keyboardOptions = keyboard,
        keyboardActions = KeyboardActions(onDone = { onDone() }, onGo = { onDone() }),
        modifier = modifier,
        decorationBox = { inner ->
            Box(
                Modifier
                    .clip(shape)
                    .background(c.surface)
                    .border(1.dp, c.border, shape)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                if (value.isEmpty()) Text(placeholder, color = c.muted, fontSize = 16.sp)
                inner()
            }
        },
    )
}

/** `.tasksheet__label`: small caps over a group. */
@Composable
fun SectionLabel(text: String) {
    Text(text.uppercase(), color = Tm.colors.muted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.06.em)
}

/** `.matrix__axis`: small, spaced, muted capitals. */
@Composable
fun AxisLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier = modifier, color = Tm.colors.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.08.em, maxLines = 1)
}

/** `writing-mode: vertical-rl; transform: rotate(180deg)`: text read bottom to top. */
fun Modifier.vertical(): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(Constraints(maxWidth = if (constraints.hasBoundedHeight) constraints.maxHeight else Constraints.Infinity))
    layout(p.height, p.width) {
        p.placeWithLayer(-(p.width - p.height) / 2, (p.width - p.height) / 2) { rotationZ = -90f }
    }
}
