package com.tamir.drift.domain.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

class ShabbatTimesTest {

    private val friday = LocalDate.of(2026, 12, 18)
    private val saturday = friday.plusDays(1)

    private fun minuteOf(t: java.time.LocalDateTime) = t.hour * 60 + t.minute

    @Test fun winterShabbatEntryAndExitAreNearTheRealTimes() {
        val w = ShabbatTimes.windowFrom(friday)
        // Tel Aviv: candle lighting about 16:22, Shabbat exit about 17:20.
        assertTrue(abs(minuteOf(w.entry) - (16 * 60 + 22)) <= 4)
        assertTrue(abs(minuteOf(w.exit) - (17 * 60 + 20)) <= 4)
        assertEquals(friday, w.entry.toLocalDate())
        assertEquals(saturday, w.exit.toLocalDate())
    }

    @Test fun summerShabbatUsesSummerTime() {
        val w = ShabbatTimes.windowFrom(LocalDate.of(2027, 6, 18))
        // Sunset about 19:50 summer time, so entry about 19:32.
        assertTrue(abs(minuteOf(w.entry) - (19 * 60 + 32)) <= 5)
    }

    @Test fun windowAroundOnlyOnFridayAndSaturday() {
        assertEquals(ShabbatTimes.windowFrom(friday), ShabbatTimes.windowAround(saturday))
        assertNull(ShabbatTimes.windowAround(friday.minusDays(2)))
    }

    @Test fun fridayShiftIsPartlyShabbat() {
        val w = ShabbatTimes.windowFrom(friday)
        val expected = ChronoUnit.MINUTES.between(w.entry, friday.atTime(20, 0))
        assertEquals(expected, ShabbatTimes.shabbatMinutes(friday, 12 * 60, 20 * 60))
    }

    @Test fun saturdayDayShiftIsAllShabbat() {
        assertEquals(8 * 60L, ShabbatTimes.shabbatMinutes(saturday, 8 * 60, 16 * 60))
    }

    @Test fun saturdayNightAfterExitIsNotShabbat() {
        assertEquals(0L, ShabbatTimes.shabbatMinutes(saturday, 18 * 60 + 30, 2 * 60))
    }

    @Test fun nightShiftFromFridayCrossingMidnightCounts() {
        // Friday 22:00 → Saturday 06:00: all inside Shabbat.
        assertEquals(8 * 60L, ShabbatTimes.shabbatMinutes(friday, 22 * 60, 6 * 60))
    }

    @Test fun weekdayIsNotShabbat() {
        assertEquals(0L, ShabbatTimes.shabbatMinutes(friday.minusDays(3), 8 * 60, 16 * 60))
    }

    @Test fun payCountsOnlyShabbatHoursAtTheMultiplier() {
        val rate = RateSnapshot(40_00L, 1.5)
        // Saturday 08:00–16:00: 8 h × 40 × 1.5 = 480 ₪.
        assertEquals(480_00L, ShiftCalculator.pay(PayType.HOURLY, 8.0, rate, false, saturday, 8 * 60, 16 * 60))
        assertTrue(ShiftCalculator.shabbatFlag(PayType.HOURLY, false, saturday, 8 * 60, 16 * 60))
        // Thursday with the switch on but times given: the clock wins, no Shabbat hours.
        val thursday = friday.minusDays(1)
        assertEquals(320_00L, ShiftCalculator.pay(PayType.HOURLY, 8.0, rate, true, thursday, 8 * 60, 16 * 60))
        assertFalse(ShiftCalculator.shabbatFlag(PayType.HOURLY, true, thursday, 8 * 60, 16 * 60))
        // Hours only: the switch decides, for the whole shift.
        assertEquals(480_00L, ShiftCalculator.pay(PayType.HOURLY, 8.0, rate, true, thursday, null, null))
    }

    @Test fun fridayEveningPayMixesRates() {
        val rate = RateSnapshot(40_00L, 1.5)
        val inShabbat = ShabbatTimes.shabbatMinutes(friday, 12 * 60, 20 * 60) / 60.0
        val expected = Math.round(((8.0 - inShabbat) + inShabbat * 1.5) * 40_00L)
        assertEquals(expected, ShiftCalculator.pay(PayType.HOURLY, 8.0, rate, false, friday, 12 * 60, 20 * 60))
    }
}
