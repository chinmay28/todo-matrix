package io.github.chinmay28.todomatrix

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import io.github.chinmay28.todomatrix.core.AppMode
import io.github.chinmay28.todomatrix.core.Counts
import io.github.chinmay28.todomatrix.core.Launches
import io.github.chinmay28.todomatrix.core.Quadrant
import io.github.chinmay28.todomatrix.core.Store

/**
 * The phone's matrix on the home screen: each quadrant's open count, read
 * straight from the phone mode's tasks ([TodoMatrixApp.tasks]); tap one to add
 * a task to it there. Redrawn after every change to those tasks.
 *
 * It is the phone mode's widget whichever mode is in use: a server's page
 * keeps its tasks in its own web storage, which nothing outside it can read.
 */
class CountsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        draw(context, manager, ids, countsOf(context))
    }

    companion object {
        private val cells = mapOf(
            Quadrant.DO to (R.id.cell_do to R.id.count_do),
            Quadrant.SCHEDULE to (R.id.cell_schedule to R.id.count_schedule),
            Quadrant.DELEGATE to (R.id.cell_delegate to R.id.count_delegate),
            Quadrant.LATER to (R.id.cell_later to R.id.count_later),
        )

        private fun countsOf(context: Context): Counts? =
            runCatching { Store.openCounts(TodoMatrixApp.of(context).tasks.state) }.getOrNull()

        /** The tasks changed: redraw every placed widget. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, CountsWidget::class.java))
            if (ids.isNotEmpty()) draw(context, manager, ids, countsOf(context))
        }

        private fun draw(context: Context, manager: AppWidgetManager, ids: IntArray, counts: Counts?) {
            val views = RemoteViews(context.packageName, R.layout.widget_counts)
            for ((q, ids2) in cells) {
                val (cell, count) = ids2
                views.setTextViewText(count, counts?.label(q) ?: context.getString(R.string.widget_unknown))
                val add = Intent(context, MainActivity::class.java)
                    .setAction(Launches.ACTION_ADD)
                    .putExtra(Launches.EXTRA_QUADRANT, q.id)
                    .putExtra(Launches.EXTRA_MODE, AppMode.PHONE.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                views.setOnClickPendingIntent(
                    cell,
                    PendingIntent.getActivity(context, q.ordinal, add, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                )
            }
            manager.updateAppWidget(ids, views)
        }
    }
}
