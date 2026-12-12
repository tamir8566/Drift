package com.tamir.drift.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tamir.drift.R
import com.tamir.drift.data.db.JobEntity
import com.tamir.drift.data.db.pay
import com.tamir.drift.di.AppGraph
import com.tamir.drift.domain.work.PayType
import com.tamir.drift.ui.LocalAppGraph
import com.tamir.drift.ui.components.Chip
import com.tamir.drift.ui.components.DriftTextField
import com.tamir.drift.ui.components.PrimaryButton
import com.tamir.drift.ui.components.SecondaryButton
import com.tamir.drift.ui.theme.DriftColors
import com.tamir.drift.ui.theme.DriftTheme
import com.tamir.drift.ui.theme.DriftType

/**
 * Sets the fixed shift of one "משמרת קבועה" widget: the job, and for an hourly job its start and
 * end time. Opens when the widget is placed (and again on "עריכת הווידג'ט" where the launcher
 * offers it). Closing without saving leaves the widget unplaced.
 */
class FixedShiftConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Until saved, backing out cancels the placement.
        setResult(Activity.RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val graph = AppGraph.get(this)
        val existing = FixedShifts.get(this, widgetId)
        setContent {
            CompositionLocalProvider(LocalAppGraph provides graph, LocalLayoutDirection provides LayoutDirection.Rtl) {
                DriftTheme {
                    FixedShiftForm(existing, onCancel = { finish() }) { config ->
                        FixedShifts.save(this, widgetId, config)
                        FixedShiftWidget.draw(this, AppWidgetManager.getInstance(this), widgetId)
                        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
                        finish()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FixedShiftForm(existing: FixedShifts.Config?, onCancel: () -> Unit, onSave: (FixedShifts.Config) -> Unit) {
    val graph = LocalAppGraph.current
    val jobEntities by graph.work.jobs.collectAsStateWithLifecycle(initialValue = null)
    val jobs: List<JobEntity>? = jobEntities?.filter { it.isActive }
    var jobId by remember { mutableStateOf(existing?.jobId) }
    var startText by remember { mutableStateOf(existing?.startMinute?.let { FixedShifts.time(it) } ?: "") }
    var endText by remember { mutableStateOf(existing?.endMinute?.let { FixedShifts.time(it) } ?: "") }

    val job = jobs?.firstOrNull { it.id == jobId } ?: jobs?.singleOrNull()
    val daily = job?.pay == PayType.DAILY
    val start = FixedShifts.parseTime(startText)
    val end = FixedShifts.parseTime(endText)
    val timesOk = daily || (start != null && end != null && start != end)
    val valid = job != null && timesOk

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onCancel)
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
            Text(stringResource(R.string.widget_fixed_config_title), style = DriftType.Title, color = DriftColors.Text)
            Text(stringResource(R.string.widget_fixed_config_desc), style = DriftType.Label12, color = DriftColors.TextSecondary)
            when {
                jobs == null -> Text(stringResource(R.string.widget_loading), style = DriftType.Label13, color = DriftColors.TextSecondary)
                jobs.isEmpty() -> Text(stringResource(R.string.widget_no_jobs), style = DriftType.Label13, color = DriftColors.TextSecondary)
                else -> {
                    Text(stringResource(R.string.widget_which_job), style = DriftType.Label12, color = DriftColors.TextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        jobs.forEach { j -> Chip(j.name, j.id == job?.id, { jobId = j.id }) }
                    }
                    if (daily) {
                        Text(stringResource(R.string.widget_daily_job), style = DriftType.Label12, color = DriftColors.TextSecondary)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            DriftTextField(
                                startText, { startText = it }, stringResource(R.string.widget_fixed_start), keyboardType = KeyboardType.Number,
                                isError = startText.isNotBlank() && start == null, imeAction = ImeAction.Next, modifier = Modifier.weight(1f),
                            )
                            DriftTextField(
                                endText, { endText = it }, stringResource(R.string.widget_fixed_end), keyboardType = KeyboardType.Number,
                                isError = endText.isNotBlank() && end == null, imeAction = ImeAction.Done, modifier = Modifier.weight(1f),
                            )
                        }
                        if (start != null && end != null && start != end) {
                            Text(
                                stringResource(R.string.widget_fixed_hours, FixedShifts.hours(start, end).let { h -> if (h % 1.0 == 0.0) h.toLong().toString() else "%.2f".format(h).trimEnd('0') }),
                                style = DriftType.Label12, color = DriftColors.TextSecondary,
                            )
                        }
                    }
                    PrimaryButton(stringResource(R.string.save), onClick = {
                        val j = job ?: return@PrimaryButton
                        onSave(FixedShifts.Config(j.id, j.name, if (daily) null else start, if (daily) null else end))
                    }, enabled = valid)
                }
            }
            SecondaryButton(stringResource(R.string.cancel), onClick = onCancel)
        }
    }
}
