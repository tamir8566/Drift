package com.tamir.drift.widget

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tamir.drift.R
import com.tamir.drift.data.repo.Money
import com.tamir.drift.data.repo.toJobSummaries
import com.tamir.drift.data.repo.toShiftSummaries
import com.tamir.drift.di.AppGraph
import com.tamir.drift.domain.money.AmountInput
import com.tamir.drift.domain.work.JobPicker
import com.tamir.drift.domain.work.QuickShift
import com.tamir.drift.feedback.DriftSound
import com.tamir.drift.domain.work.ShabbatTimes
import com.tamir.drift.domain.work.ShiftCalculator
import com.tamir.drift.ui.LocalAppGraph
import com.tamir.drift.ui.components.Chip
import com.tamir.drift.ui.components.DriftTextField
import com.tamir.drift.ui.components.FocusOnOpen
import com.tamir.drift.ui.components.PrimaryButton
import com.tamir.drift.ui.components.SecondaryButton
import com.tamir.drift.ui.format.Fmt
import com.tamir.drift.ui.theme.DriftColors
import com.tamir.drift.ui.theme.DriftTheme
import com.tamir.drift.ui.theme.DriftType
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * The small window the home-screen widget opens: which job, how many hours, today or yesterday,
 * an optional bonus. "שמירה" saves exactly like a shift entered in the app (WorkRepository.addShift:
 * the job's current rate, the Shabbat rate on Saturday, the job's travel reimbursement), shows a
 * short confirmation and closes. Tapping outside the card closes without saving.
 */
class QuickShiftActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = AppGraph.get(this)
        setContent {
            CompositionLocalProvider(LocalAppGraph provides graph, LocalLayoutDirection provides LayoutDirection.Rtl) {
                DriftTheme {
                    QuickShiftWindow(onClose = { finish() })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickShiftWindow(onClose: () -> Unit) {
    val graph = LocalAppGraph.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val jobEntities by graph.work.jobs.collectAsStateWithLifecycle(initialValue = null)
    val shiftEntities by graph.work.shifts.collectAsStateWithLifecycle(initialValue = null)

    var yesterday by remember { mutableStateOf(false) }
    var jobId by remember { mutableStateOf<Long?>(null) }
    var hoursText by remember { mutableStateOf("") }
    // Number of hours, or start and end (then the Shabbat hours are worked out from the clock).
    var timesMode by remember { mutableStateOf(false) }
    var startText by remember { mutableStateOf("") }
    var endText by remember { mutableStateOf("") }
    var bonusText by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val hoursFocus = remember { FocusRequester() }
    // Load the sounds now, so the coins sound is ready when the shift is saved.
    LaunchedEffect(Unit) { graph.sounds.warmUp() }

    val jobs = jobEntities?.toJobSummaries()?.filter { it.isActive }
    val shifts = shiftEntities?.toShiftSummaries()
    val date = LocalDate.now().minusDays(if (yesterday) 1 else 0)

    // First load: the job usually worked on this weekday, and the hours of its last shift.
    LaunchedEffect(jobs != null, shifts != null) {
        if (jobs != null && shifts != null && jobId == null) {
            val id = JobPicker.defaultJobId(date, jobs, shifts) ?: jobs.firstOrNull()?.id
            jobId = id
            jobs.firstOrNull { it.id == id }?.let { job ->
                hoursText = lastHours(job.id, jobs, shifts)
                QuickShift.template(job, shifts)?.let { t ->
                    val a = t.startMinute
                    val b = t.endMinute
                    if (a != null && b != null) {
                        timesMode = true
                        startText = ShiftCalculator.formatClock(a)
                        endText = ShiftCalculator.formatClock(b)
                    }
                }
            }
        }
    }

    val job = jobs?.firstOrNull { it.id == jobId }
    val startMin = ShiftCalculator.parseClock(startText)
    val endMin = ShiftCalculator.parseClock(endText)
    val timed = timesMode && job?.isDaily != true
    val hours = when {
        job?.isDaily == true -> 0.0
        timed -> if (startMin != null && endMin != null) ShiftCalculator.hoursBetween(startMin, endMin) else null
        else -> AmountInput.parse(hoursText)?.takeIf { it > 0.0 && it <= 24.0 }
    }
    val shabbatHoursIn = if (timed && startMin != null && endMin != null) ShabbatTimes.shabbatHours(date, startMin, endMin) else 0.0
    val bonusValue = AmountInput.parse(bonusText)
    val bonusOk = bonusText.isBlank() || (bonusValue != null && bonusValue >= 0.0)
    val valid = job != null && hours != null && bonusOk && !saving

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(20.dp).fillMaxWidth()
                .background(DriftColors.Background, RoundedCornerShape(24.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.widget_quick_shift_title), style = DriftType.Title, color = DriftColors.Text)

            if (jobs == null) {
                Text(stringResource(R.string.widget_loading), style = DriftType.Label13, color = DriftColors.TextSecondary)
            } else if (jobs.isEmpty()) {
                Text(stringResource(R.string.widget_no_jobs), style = DriftType.Label13, color = DriftColors.TextSecondary)
            } else {
                Text(stringResource(R.string.widget_which_job), style = DriftType.Label12, color = DriftColors.TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    jobs.forEach { j ->
                        Chip(j.name, j.id == jobId, {
                            jobId = j.id
                            if (shifts != null) hoursText = lastHours(j.id, jobs, shifts)
                        })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(stringResource(R.string.widget_today), !yesterday, { yesterday = false })
                    Chip(stringResource(R.string.widget_yesterday), yesterday, { yesterday = true })
                }
                if (job?.isDaily == true) {
                    Text(stringResource(R.string.widget_daily_job), style = DriftType.Label12, color = DriftColors.TextSecondary)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip(stringResource(R.string.shift_mode_hours), !timesMode, { timesMode = false })
                        Chip(stringResource(R.string.shift_mode_times), timesMode, { timesMode = true })
                    }
                    if (timesMode) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            DriftTextField(
                                startText, { startText = it }, stringResource(R.string.shift_start), modifier = Modifier.weight(1f),
                                placeholder = "09:00", keyboardType = KeyboardType.Number,
                                isError = startText.isNotBlank() && startMin == null, imeAction = ImeAction.Next,
                                onFocusLost = { ShiftCalculator.normalizeClock(startText)?.let { startText = it } },
                            )
                            DriftTextField(
                                endText, { endText = it }, stringResource(R.string.shift_end), modifier = Modifier.weight(1f),
                                placeholder = "17:00", keyboardType = KeyboardType.Number,
                                isError = endText.isNotBlank() && endMin == null, imeAction = ImeAction.Next,
                                onFocusLost = { ShiftCalculator.normalizeClock(endText)?.let { endText = it } },
                            )
                        }
                        if (hours != null) {
                            Text(
                                stringResource(R.string.work_hours_value, ShiftCalculator.formatHours(hours)) +
                                    if (shabbatHoursIn > 0.0) " · " + stringResource(R.string.shift_shabbat_auto, ShiftCalculator.formatHours(shabbatHoursIn)) else "",
                                style = DriftType.Label12,
                                color = if (shabbatHoursIn > 0.0) DriftColors.Lime else DriftColors.TextSecondary,
                            )
                        }
                    } else {
                        DriftTextField(
                            hoursText, { hoursText = it }, stringResource(R.string.widget_hours), keyboardType = KeyboardType.Decimal,
                            isError = hoursText.isNotBlank() && hours == null, imeAction = ImeAction.Next, focusRequester = hoursFocus,
                        )
                        FocusOnOpen(hoursFocus, enabled = jobs.size == 1)
                    }
                }
                DriftTextField(
                    bonusText, { bonusText = it }, stringResource(R.string.shift_bonus), keyboardType = KeyboardType.Decimal,
                    isError = !bonusOk, imeAction = ImeAction.Done,
                )
                PrimaryButton(stringResource(R.string.save), onClick = {
                    val j = job ?: return@PrimaryButton
                    val h = hours ?: return@PrimaryButton
                    saving = true
                    val bonus = if (bonusText.isBlank()) 0L else bonusValue?.let { Money.toAgorot(it) } ?: 0L
                    val travel = shifts?.let { s -> QuickShift.template(j, s)?.let { QuickShift.travelFor(j, it) } } ?: j.travelPerShiftAgorot
                    scope.launch {
                        val id = graph.work.addShift(
                            jobId = j.id, date = date,
                            startTime = if (timed) startMin else null, endTime = if (timed) endMin else null, hours = h,
                            isShabbatRate = date.dayOfWeek == DayOfWeek.SATURDAY, manualAmountAgorot = null, note = null,
                            travelAgorot = travel, bonusAgorot = bonus,
                        )
                        val total = graph.work.getShift(id)?.let { it.amountAgorot + it.travelAgorot + it.bonusAgorot } ?: 0L
                        Toast.makeText(context, context.getString(R.string.widget_saved, j.name, Fmt.moneyExact(total)), Toast.LENGTH_SHORT).show()
                        graph.sounds.playSoon(DriftSound.SHIFT)
                        onClose()
                    }
                }, enabled = valid)
            }
            SecondaryButton(stringResource(R.string.cancel), onClick = onClose)
        }
    }
}

/** The hours of the job's last shift, as the field shows them ("8", "5.75"); empty when there is none. */
private fun lastHours(jobId: Long, jobs: List<com.tamir.drift.domain.work.JobSummary>, shifts: List<com.tamir.drift.domain.work.ShiftSummary>): String {
    val job = jobs.firstOrNull { it.id == jobId } ?: return ""
    val h = QuickShift.template(job, shifts)?.hours ?: return ""
    if (h <= 0.0) return ""
    return if (h % 1.0 == 0.0) h.toLong().toString() else h.toBigDecimal().stripTrailingZeros().toPlainString()
}
