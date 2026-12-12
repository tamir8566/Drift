package com.tamir.drift.widget

import android.content.Context

/**
 * The fixed shift of each "משמרת קבועה" widget, by widget id. Kept in plain SharedPreferences
 * (small, read synchronously when the widget is drawn). Times are minutes from midnight; a daily
 * job has no times.
 */
object FixedShifts {

    data class Config(val jobId: Long, val jobName: String, val startMinute: Int?, val endMinute: Int?)

    private const val FILE = "fixed_shift_widgets"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun get(context: Context, widgetId: Int): Config? {
        val p = prefs(context)
        val job = p.getLong("${widgetId}_job", -1L)
        if (job < 0L) return null
        val start = p.getInt("${widgetId}_start", -1).takeIf { it >= 0 }
        val end = p.getInt("${widgetId}_end", -1).takeIf { it >= 0 }
        return Config(job, p.getString("${widgetId}_name", "") ?: "", start, end)
    }

    fun save(context: Context, widgetId: Int, config: Config) {
        prefs(context).edit()
            .putLong("${widgetId}_job", config.jobId)
            .putString("${widgetId}_name", config.jobName)
            .putInt("${widgetId}_start", config.startMinute ?: -1)
            .putInt("${widgetId}_end", config.endMinute ?: -1)
            .apply()
    }

    fun remove(context: Context, widgetId: Int) {
        prefs(context).edit()
            .remove("${widgetId}_job").remove("${widgetId}_name").remove("${widgetId}_start").remove("${widgetId}_end")
            .apply()
    }

    /** "08:00" for 480. */
    fun time(minute: Int): String = "%02d:%02d".format(minute / 60, minute % 60)

    /** "08:00" or "8:00" → 480; null when it is not a time. */
    fun parseTime(text: String): Int? {
        val m = Regex("""^\s*(\d{1,2})[:.](\d{2})\s*$""").find(text) ?: return null
        val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
        return if (h in 0..23 && min in 0..59) h * 60 + min else null
    }

    /** Hours between two times; a shift that ends after midnight counts into the next day. */
    fun hours(start: Int, end: Int): Double {
        val minutes = if (end > start) end - start else end + 24 * 60 - start
        return minutes / 60.0
    }
}
