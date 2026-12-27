package com.tamir.drift.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.Toast
import com.tamir.drift.R
import com.tamir.drift.di.AppGraph
import com.tamir.drift.feedback.DriftSound
import com.tamir.drift.ui.format.Fmt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * The home-screen widget "משמרת קבועה". When it is placed, [FixedShiftConfigActivity] asks for
 * the job and the hours; after that one tap adds that shift for today, through the same
 * WorkRepository.addShift as a shift entered in the app. A second tap on the same day for the
 * same job adds nothing and says so. Every placed widget has its own fixed shift.
 */
class FixedShiftWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) draw(context, manager, id)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        for (id in appWidgetIds) FixedShifts.remove(context, id)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != ACTION_ADD) return
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val config = FixedShifts.get(context, id) ?: return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val sounds = AppGraph.get(context).sounds
                sounds.warmUp() // the samples load while the shift is saved
                val (message, added) = addToday(context, config)
                withContext(Dispatchers.Main) { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
                if (added) {
                    sounds.playSoon(DriftSound.SHIFT)
                    delay(SOUND_GRACE_MS) // keep the receiver alive while the coins sound plays
                }
            } finally {
                pending.finish()
            }
        }
    }

    /** Adds today's shift; returns the message to show and whether a shift was added. */
    private suspend fun addToday(context: Context, config: FixedShifts.Config): Pair<String, Boolean> {
        val graph = AppGraph.get(context)
        val job = graph.work.getJob(config.jobId) ?: return context.getString(R.string.widget_fixed_job_gone) to false
        val today = LocalDate.now()
        val day = today.toEpochDay()
        if (graph.work.getShifts().any { it.jobId == job.id && it.date == day }) {
            return context.getString(R.string.widget_fixed_exists, job.name) to false
        }
        val start = config.startMinute
        val end = config.endMinute
        val hours = if (start != null && end != null) FixedShifts.hours(start, end) else 0.0
        val id = graph.work.addShift(
            jobId = job.id, date = today, startTime = start, endTime = end, hours = hours,
            isShabbatRate = today.dayOfWeek == DayOfWeek.SATURDAY, manualAmountAgorot = null, note = null,
            travelAgorot = job.travelPerShiftAgorot,
        )
        val total = graph.work.getShift(id)?.let { it.amountAgorot + it.travelAgorot + it.bonusAgorot } ?: 0L
        return context.getString(R.string.widget_saved, job.name, Fmt.moneyExact(total)) to true
    }

    companion object {
        const val ACTION_ADD = "com.tamir.drift.widget.ADD_FIXED_SHIFT"
        private const val SOUND_GRACE_MS = 1_500L

        /** Draws one widget: the job and its hours, or "להגדרה" before it is set. */
        fun draw(context: Context, manager: AppWidgetManager, id: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_fixed_shift)
            val config = FixedShifts.get(context, id)
            val click = if (config == null) {
                views.setTextViewText(R.id.fixed_title, context.getString(R.string.widget_fixed_title))
                views.setTextViewText(R.id.fixed_sub, context.getString(R.string.widget_fixed_unset))
                PendingIntent.getActivity(
                    context, id,
                    Intent(context, FixedShiftConfigActivity::class.java)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            } else {
                views.setTextViewText(R.id.fixed_title, config.jobName)
                views.setTextViewText(
                    R.id.fixed_sub,
                    if (config.startMinute != null && config.endMinute != null) {
                        context.getString(R.string.widget_fixed_sub, FixedShifts.time(config.startMinute), FixedShifts.time(config.endMinute))
                    } else {
                        context.getString(R.string.widget_fixed_sub_daily)
                    },
                )
                PendingIntent.getBroadcast(
                    context, id,
                    Intent(context, FixedShiftWidget::class.java).setAction(ACTION_ADD).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            views.setOnClickPendingIntent(R.id.fixed_root, click)
            manager.updateAppWidget(id, views)
        }
    }
}
