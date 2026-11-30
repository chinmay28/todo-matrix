package io.github.chinmay28.todomatrix.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.chinmay28.todomatrix.core.Quadrant

/**
 * The web app's design tokens (src/styles.css `:root` and its
 * `prefers-color-scheme: dark` block), one for one, so the phone mode looks
 * like the page. res/values{,-night}/colors.xml carry the same values for
 * the view-based screens and the widget.
 */
@Immutable
data class TmColors(
    val bg: Color,
    val surface: Color,
    val text: Color,
    val muted: Color,
    val border: Color,
    val danger: Color,
    val doColor: Color,
    val schedule: Color,
    val delegate: Color,
    val later: Color,
) {
    /** `.q-<id> { --q: var(--c-<id>) }` */
    fun q(q: Quadrant): Color = when (q) {
        Quadrant.DO -> doColor
        Quadrant.SCHEDULE -> schedule
        Quadrant.DELEGATE -> delegate
        Quadrant.LATER -> later
    }
}

val LightTokens = TmColors(
    bg = Color(0xFFFAFAFA),
    surface = Color(0xFFFFFFFF),
    text = Color(0xFF1A1A1A),
    muted = Color(0xFF6B7280),
    border = Color(0xFFE5E7EB),
    danger = Color(0xFFEF4444),
    doColor = Color(0xFFEF4444),
    schedule = Color(0xFF3B82F6),
    delegate = Color(0xFFF59E0B),
    later = Color(0xFF71717A),
)

val DarkTokens = TmColors(
    bg = Color(0xFF18181B),
    surface = Color(0xFF232327),
    text = Color(0xFFF4F4F5),
    muted = Color(0xFFA1A1AA),
    border = Color(0xFF3F3F46),
    danger = Color(0xFFEF4444),
    doColor = Color(0xFFF87171),
    schedule = Color(0xFF60A5FA),
    delegate = Color(0xFFFBBF24),
    later = Color(0xFFA1A1AA),
)

/** --radius: 14px. */
val Radius = 14.dp

/** ui-monospace, as the web uses it for the version and the badge handle. */
val Mono = FontFamily.Monospace

val LocalTm = staticCompositionLocalOf { LightTokens }

object Tm {
    val colors: TmColors
        @Composable get() = LocalTm.current
}

@Composable
fun TodoMatrixTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val t = if (dark) DarkTokens else LightTokens
    val scheme = if (dark) {
        darkColorScheme(
            primary = t.text, onPrimary = t.bg, background = t.bg, onBackground = t.text,
            surface = t.surface, onSurface = t.text, surfaceContainerLow = t.surface, surfaceContainer = t.surface,
            surfaceContainerHigh = t.surface, onSurfaceVariant = t.muted, outline = t.border, outlineVariant = t.border, error = t.danger,
        )
    } else {
        lightColorScheme(
            primary = t.text, onPrimary = t.bg, background = t.bg, onBackground = t.text,
            surface = t.surface, onSurface = t.text, surfaceContainerLow = t.surface, surfaceContainer = t.surface,
            surfaceContainerHigh = t.surface, onSurfaceVariant = t.muted, outline = t.border, outlineVariant = t.border, error = t.danger,
        )
    }
    CompositionLocalProvider(LocalTm provides t) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
