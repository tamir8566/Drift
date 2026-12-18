package com.tamir.drift.domain.work

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * When the Shabbat rate applies: from Shabbat entry on Friday (candle lighting, [ENTRY_BEFORE_SUNSET_MIN]
 * minutes before sunset) until Shabbat exit on Saturday ([EXIT_AFTER_SUNSET_MIN] minutes after
 * sunset). Sunset is computed offline (the sunrise equation, about a minute off) for a fixed point
 * in central Israel, and shown in Israel time, summer time included. Nothing is fetched.
 */
object ShabbatTimes {

    /** A fixed point in central Israel; a few kilometres either way move sunset by under a minute. */
    private const val LATITUDE = 32.08
    private const val LONGITUDE = 34.78
    const val ENTRY_BEFORE_SUNSET_MIN = 18L
    const val EXIT_AFTER_SUNSET_MIN = 40L
    val ZONE: ZoneId = ZoneId.of("Asia/Jerusalem")

    /** One Shabbat: entry on Friday and exit on Saturday, as Israel clock times. */
    data class Window(val entry: LocalDateTime, val exit: LocalDateTime)

    /** Sunset on [date] at the fixed point, as an instant. */
    fun sunset(date: LocalDate): Instant {
        val julianDay = date.toEpochDay() + 2440588L
        val n = julianDay - 2451545.0 + 0.0008
        val meanSolarNoon = n - LONGITUDE / 360.0
        val m = norm(357.5291 + 0.98560028 * meanSolarNoon)
        val c = 1.9148 * sinD(m) + 0.02 * sinD(2 * m) + 0.0003 * sinD(3 * m)
        val lambda = norm(m + c + 180.0 + 102.9372)
        val transit = 2451545.0 + meanSolarNoon + 0.0053 * sinD(m) - 0.0069 * sinD(2 * lambda)
        val sinDecl = sinD(lambda) * sinD(23.4397)
        val cosDecl = cos(asin(sinDecl))
        val cosHour = (sinD(-0.833) - sinD(LATITUDE) * sinDecl) / (cosD(LATITUDE) * cosDecl)
        val hourAngle = Math.toDegrees(acos(cosHour.coerceIn(-1.0, 1.0)))
        val setJulian = transit + hourAngle / 360.0
        val epochMillis = ((setJulian - 2440587.5) * 86_400_000.0).roundToLong()
        return Instant.ofEpochMilli(epochMillis)
    }

    /** The Shabbat that starts on [friday] (which must be a Friday). */
    fun windowFrom(friday: LocalDate): Window {
        val entry = LocalDateTime.ofInstant(sunset(friday), ZONE).minusMinutes(ENTRY_BEFORE_SUNSET_MIN)
        val exit = LocalDateTime.ofInstant(sunset(friday.plusDays(1)), ZONE).plusMinutes(EXIT_AFTER_SUNSET_MIN)
        return Window(entry.truncatedTo(ChronoUnit.MINUTES), exit.truncatedTo(ChronoUnit.MINUTES))
    }

    /** The Shabbat around [date]: Friday → that Friday, Saturday → the day before; else null. */
    fun windowAround(date: LocalDate): Window? = when (date.dayOfWeek) {
        DayOfWeek.FRIDAY -> windowFrom(date)
        DayOfWeek.SATURDAY -> windowFrom(date.minusDays(1))
        else -> null
    }

    /**
     * Minutes of a shift on [date] from [startMinute] to [endMinute] (minutes from midnight; an end
     * at or before the start is on the next day) that fall inside a Shabbat.
     */
    fun shabbatMinutes(date: LocalDate, startMinute: Int, endMinute: Int): Long {
        val from = date.atStartOfDay().plusMinutes(startMinute.toLong())
        val endDay = if (endMinute <= startMinute) date.plusDays(1) else date
        val to = endDay.atStartOfDay().plusMinutes(endMinute.toLong())
        var total = 0L
        // A shift is at most a day long, so only the Fridays from the day before to its end day matter.
        var d = date.minusDays(1)
        while (!d.isAfter(endDay)) {
            if (d.dayOfWeek == DayOfWeek.FRIDAY) {
                val w = windowFrom(d)
                val a = if (from.isAfter(w.entry)) from else w.entry
                val b = if (to.isBefore(w.exit)) to else w.exit
                if (b.isAfter(a)) total += ChronoUnit.MINUTES.between(a, b)
            }
            d = d.plusDays(1)
        }
        return total
    }

    fun shabbatHours(date: LocalDate, startMinute: Int, endMinute: Int): Double =
        shabbatMinutes(date, startMinute, endMinute) / 60.0

    private fun norm(deg: Double): Double = ((deg % 360.0) + 360.0) % 360.0
    private fun sinD(deg: Double): Double = sin(Math.toRadians(deg))
    private fun cosD(deg: Double): Double = cos(Math.toRadians(deg))
}
