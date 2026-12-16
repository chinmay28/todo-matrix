package io.github.chinmay28.todomatrix

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.chinmay28.todomatrix.core.FailoverEvent
import io.github.chinmay28.todomatrix.core.FailoverJournal

/**
 * Where an automatic move between servers is told — the server mode's
 * ([ServerWatch]) and the phone mode's sync's ([SyncRunner]) alike:
 *
 * - the journal ([FailoverJournal], the last 20, newest first), in the
 *   app's preferences as JSON, shown by "Failover history";
 * - the in-app notice ([notice], a snackbar on the main screen with a
 *   *History* action);
 * - a notification on its own channel, *Server failover*, which opens the
 *   app. Without the notification permission (Android 13+, asked for when a
 *   second server is saved) it is simply not posted: the notice still shows.
 *
 * Main thread only.
 */
class Failovers(private val context: Context) {
    private val prefs = context.getSharedPreferences("failover", Context.MODE_PRIVATE)

    /** An event for the snackbar; [seq] tells two alike apart. */
    data class Notice(val event: FailoverEvent, val seq: Int)

    var journal by mutableStateOf(FailoverJournal.parse(prefs.getString(KEY_JOURNAL, null)))
        private set

    var notice by mutableStateOf<Notice?>(null)
        private set
    private var seq = 0

    fun record(event: FailoverEvent) {
        journal = journal.add(event)
        prefs.edit().putString(KEY_JOURNAL, journal.encode()).apply()
        notice = Notice(event, ++seq)
        post(event)
    }

    fun clear() {
        journal = FailoverJournal()
        prefs.edit().remove(KEY_JOURNAL).apply()
    }

    /** The snackbar has shown [n] (or been dismissed). */
    fun shown(n: Notice) {
        if (notice == n) notice = null
    }

    /** Whether posting a notification needs a permission this app does not have yet (Android 13+). */
    fun needsPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    // needsPermission() is the check; lint does not follow it into a call.
    @SuppressLint("MissingPermission")
    private fun post(event: FailoverEvent) {
        if (needsPermission()) return
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.failover_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = context.getString(R.string.failover_channel_description)
                },
            )
        }
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_failover)
            .setContentTitle(context.getString(R.string.failover_title))
            .setContentText(event.notice)
            .setStyle(NotificationCompat.BigTextStyle().bigText(event.notice))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setWhen(event.at)
            .setShowWhen(true)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, n)
        } catch (_: SecurityException) {
            // Revoked between the check and now: the in-app notice still shows.
        }
    }

    private companion object {
        const val KEY_JOURNAL = "journal"
        const val CHANNEL = "failover"
        const val NOTIFICATION_ID = 1
    }
}
