package io.github.chinmay28.todomatrix

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.github.chinmay28.todomatrix.core.AppMode
import io.github.chinmay28.todomatrix.core.Launches
import io.github.chinmay28.todomatrix.core.Modes

/**
 * The launcher's "Switch to phone / Switch to server", beside the four
 * static *Add to …* shortcuts (res/xml/shortcuts.xml). Dynamic, so its label
 * can name where it goes; republished whenever the mode changes.
 */
object Shortcuts {
    private const val ID = "switch"

    fun update(context: Context, mode: AppMode?) {
        val current = mode ?: return
        val target = current.other
        val intent = Intent(context, MainActivity::class.java)
            .setAction(Launches.ACTION_SWITCH)
            .putExtra(Launches.EXTRA_MODE, target.id)
        val label = Modes.shortcutLabel(current)
        val shortcut = ShortcutInfoCompat.Builder(context, ID)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_switch))
            .setIntent(intent)
            .setRank(0)
            .build()
        runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, shortcut) }
    }
}
