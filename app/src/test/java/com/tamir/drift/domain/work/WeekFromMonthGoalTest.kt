package com.tamir.drift.domain.work

import com.tamir.drift.domain.model.CategoryKeys
import com.tamir.drift.domain.model.TransactionSource
import com.tamir.drift.domain.model.TxnSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class WeekFromMonthGoalTest {

    private val zone: ZoneId = ZoneId.of("Asia/Jerusalem")
    private val rate = 50_00L
    private val goal = GoalHistory.fixed(3_100_00L) // 100 ₪ a day in a 31-day month
    private var nextId = 1L

    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)
    private fun shift(date: LocalDate, hours: Double) =
        ShiftSummary(nextId++, 1L, date.toEpochDay(), hours, ShiftCalculator.amount(hours, rate, false, 1.5))
    private fun tx(amount: Double, date: LocalDate) = TxnSummary(
        nextId++, amount, amount, "x", CategoryKeys.GROCERIES,
        LocalDateTime.of(date.year, date.month, date.dayOfMonth, 12, 0).atZone(zone).toInstant().toEpochMilli(),
        TransactionSource.GPAY,
    )

    @Test fun weekGetsItsShareOfTheMonthStillMissing() {
        // Week 3–9.1.2027; nothing saved on 1–2.1: 3,100 × 7 / 29 days left.
        val w = GoalCalculator.weekFromMonthGoal(emptyList(), emptyList(), d(2027, 1, 5), zone, goal)
        assertEquals(d(2027, 1, 3), w.range.start)
        assertEquals(Math.round(3_100_00.0 * 7 / 29), w.goalAgorot)
        val fm = w.fromMonth!!
        assertEquals(3_100_00L, fm.monthRemainingAgorot)
        assertEquals(29, fm.monthDaysLeft)
        assertEquals(7, fm.weekDaysInMonth)
        assertNull(fm.nextMonth)
    }

    @Test fun earningMoreEarlierLowersTheWeekGoal() {
        val shifts = listOf(shift(d(2027, 1, 1), 8.0)) // 400 ₪
        val w = GoalCalculator.weekFromMonthGoal(shifts, emptyList(), d(2027, 1, 5), zone, goal)
        assertEquals(Math.round(2_700_00.0 * 7 / 29), w.goalAgorot)
    }

    @Test fun spendingBeforeTheWeekRaisesIt() {
        val w = GoalCalculator.weekFromMonthGoal(emptyList(), listOf(tx(300.0, d(2027, 1, 2))), d(2027, 1, 5), zone, goal)
        assertEquals(Math.round(3_400_00.0 * 7 / 29), w.goalAgorot)
    }

    @Test fun goalStaysPutWhileTheWeeksShiftsComeIn() {
        val before = GoalCalculator.weekFromMonthGoal(emptyList(), emptyList(), d(2027, 1, 5), zone, goal)
        val shifts = listOf(shift(d(2027, 1, 4), 8.0))
        val after = GoalCalculator.weekFromMonthGoal(shifts, emptyList(), d(2027, 1, 5), zone, goal)
        assertEquals(before.goalAgorot, after.goalAgorot)
        assertEquals(400_00L, after.incomeAgorot)
        assertEquals(400_00L - after.goalAgorot, after.balanceAgorot)
    }

    @Test fun weekAcrossMonthEndAddsNextMonthsDays() {
        // Week 27.12.2026–2.1.2027: December still misses 2,700 ₪ (all in this week), plus 2/31 of January.
        val shifts = listOf(shift(d(2026, 12, 1), 8.0))
        val w = GoalCalculator.weekFromMonthGoal(shifts, emptyList(), d(2026, 12, 31), zone, goal)
        val fm = w.fromMonth!!
        assertEquals(2_700_00L, fm.thisMonthPartAgorot)
        assertEquals(YearMonth.of(2027, 1), fm.nextMonth)
        assertEquals(Math.round(3_100_00.0 * 2 / 31), fm.nextMonthPartAgorot)
        assertEquals(fm.thisMonthPartAgorot + fm.nextMonthPartAgorot, w.goalAgorot)
    }

    @Test fun reachedMonthLeavesNoWeekGoal() {
        val shifts = listOf(shift(d(2027, 1, 4), 80.0)) // 4,000 ₪
        val w = GoalCalculator.weekFromMonthGoal(shifts, emptyList(), d(2027, 1, 12), zone, goal)
        assertEquals(0L, w.goalAgorot)
        assertTrue(w.fromMonth!!.isCovered)
    }

    @Test fun missingMonthIsNotCovered() {
        val w = GoalCalculator.weekFromMonthGoal(emptyList(), emptyList(), d(2027, 1, 12), zone, goal)
        assertFalse(w.fromMonth!!.isCovered)
    }
}
