package com.tamir.drift.ui.screens.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings as SysSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tamir.drift.BuildConfig
import com.tamir.drift.R
import com.tamir.drift.backup.BackupManager
import com.tamir.drift.backup.BackupScheduler
import com.tamir.drift.capture.CaptureStatus
import com.tamir.drift.data.db.Origin
import com.tamir.drift.data.settings.Settings
import com.tamir.drift.domain.backup.BackupFiles
import com.tamir.drift.domain.money.AmountInput
import com.tamir.drift.domain.money.Currencies
import com.tamir.drift.domain.work.ShiftCalculator
import com.tamir.drift.notify.WeeklySummaryScheduler
import com.tamir.drift.notify.WorkSummaryScheduler
import com.tamir.drift.ui.LocalAppGraph
import com.tamir.drift.ui.components.ChoiceRow
import com.tamir.drift.ui.components.DateField
import com.tamir.drift.ui.components.DriftDialog
import com.tamir.drift.ui.components.DriftTextField
import com.tamir.drift.ui.components.EmptyNote
import com.tamir.drift.ui.components.FocusOnOpen
import com.tamir.drift.ui.components.GlassCard
import com.tamir.drift.ui.components.HairlineDivider
import com.tamir.drift.ui.components.ScreenHeader
import com.tamir.drift.ui.components.SectionHeader
import com.tamir.drift.ui.components.SwitchRow
import com.tamir.drift.ui.components.parseDate
import com.tamir.drift.ui.components.toFieldText
import com.tamir.drift.ui.deleteLearnedRuleWithUndo
import com.tamir.drift.ui.format.Fmt
import com.tamir.drift.ui.theme.DriftColors
import com.tamir.drift.ui.theme.DriftType
import com.tamir.drift.update.LocalUpdateController
import com.tamir.drift.update.UpdateChecker
import com.tamir.drift.update.textRes
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * PRD "הגדרות".
 *
 * "גיבוי": "גיבוי עכשיו" writes one zip (database + settings) to a document the user creates;
 * "שחזור מגיבוי" reads a document the user opens, checks it, and only after a confirmation that
 * names the backup's date replaces the data and restarts the app; "גיבוי אוטומטי שבועי" writes a
 * dated file once a week into a folder picked once. No storage permission is involved, and the
 * group says plainly that the file is not encrypted.
 * "משוב": the three switches of the feedback package — animations, haptics, sounds.
 */
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenCalibration: () -> Unit, onOpenDebug: () -> Unit, onOpenAll: () -> Unit, onOpenBudget: () -> Unit) {
    val graph = LocalAppGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by graph.settings.settings.collectAsStateWithLifecycle(initialValue = null)
    val rules by graph.categories.rules.collectAsStateWithLifecycle(initialValue = emptyList())
    val updateController = LocalUpdateController.current

    // Permission states refresh when returning from system settings.
    var refresh by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notifAccess = remember(refresh) { CaptureStatus.listenerEnabled(context) }
    val smsGranted = remember(refresh) { CaptureStatus.smsGranted(context) }
    val postGranted = remember(refresh) { Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED }
    val installGranted = remember(refresh) { graph.updateChecker.canInstall() }
    val batteryFree = remember(refresh) { CaptureStatus.batteryUnrestricted(context) }
    val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refresh++
        // Permanently denied → the only way is the app's system settings page.
        if (!granted) context.startActivitySafely(appDetailsIntent(context))
    }
    val postLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }

    var editSenders by remember { mutableStateOf(false) }
    var editPackages by remember { mutableStateOf(false) }
    var pickApps by remember { mutableStateOf(false) }
    var editWeekly by remember { mutableStateOf(false) }
    var editTrackingStart by remember { mutableStateOf(false) }
    // The currency ("USD" / "EUR" / "GBP") whose rate is being edited.
    var editFx by remember { mutableStateOf<String?>(null) }
    var updateStatus by remember { mutableStateOf<String?>(null) }

    // Backup and restore. The picked documents and the folder come from the system file picker,
    // so no storage permission is needed.
    var backupBusy by remember { mutableStateOf(false) }
    var restoreBusy by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(false) }
    var restoreReady by remember { mutableStateOf<BackupManager.RestoreCheck.Ready?>(null) }
    var restoreError by remember { mutableStateOf<String?>(null) }
    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupManager.ZIP_MIME)) { uri ->
        if (uri != null) {
            backupBusy = true
            // On the app scope: the file is written to its end even if this screen is left.
            graph.scope.launch {
                val ok = graph.backup.backupTo(uri)
                backupBusy = false
                graph.showMessage(context.getString(if (ok) R.string.backup_done else R.string.backup_failed))
            }
        }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            restoreBusy = true
            scope.launch {
                // Step 1: read and check the file. The current data is not touched here.
                val check: BackupManager.RestoreCheck = try {
                    graph.backup.prepareRestore(uri)
                } finally {
                    restoreBusy = false
                }
                when (check) {
                    is BackupManager.RestoreCheck.Ready -> {
                        restoreReady = check
                    }
                    BackupManager.RestoreCheck.Unreadable -> {
                        restoreError = context.getString(R.string.restore_unreadable)
                    }
                    BackupManager.RestoreCheck.NewerVersion -> {
                        restoreError = context.getString(R.string.restore_newer)
                    }
                }
            }
        }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            graph.scope.launch {
                if (graph.backup.useFolder(uri)) {
                    graph.settings.setBackupAutoEnabled(true)
                    // A new period starts now: its first run writes the first backup into the folder.
                    BackupScheduler.schedule(context, restart = true)
                } else {
                    graph.showMessage(context.getString(R.string.backup_folder_failed))
                }
            }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item { ScreenHeader(stringResource(R.string.settings_title), onBack = onBack, backDescription = stringResource(R.string.nav_back)) }

        // Permissions
        item {
            Column {
                SectionHeader(stringResource(R.string.settings_permissions))
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        PermissionRow(
                            stringResource(R.string.settings_notification_access), stringResource(R.string.settings_notification_access_desc), notifAccess,
                        ) { context.startActivitySafely(Intent(SysSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                        HairlineDivider()
                        PermissionRow(stringResource(R.string.settings_sms_permission), stringResource(R.string.settings_sms_permission_desc), smsGranted) {
                            if (smsGranted) context.startActivitySafely(appDetailsIntent(context))
                            else smsLauncher.launch(Manifest.permission.RECEIVE_SMS)
                        }
                        HairlineDivider()
                        PermissionRow(stringResource(R.string.settings_post_notifications), stringResource(R.string.settings_post_notifications_desc), postGranted) {
                            if (Build.VERSION.SDK_INT >= 33) postLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else context.startActivitySafely(appDetailsIntent(context))
                        }
                        HairlineDivider()
                        PermissionRow(stringResource(R.string.settings_install_permission), stringResource(R.string.settings_install_permission_desc), installGranted) {
                            context.startActivitySafely(graph.updateChecker.unknownSourcesIntent())
                        }
                        HairlineDivider()
                        // Not a permission in the strict sense, but capture depends on it the same
                        // way: a phone that puts the app to sleep stops receiving messages.
                        PermissionRow(stringResource(R.string.settings_battery), stringResource(R.string.settings_battery_desc), batteryFree) {
                            if (batteryFree) context.startActivitySafely(appDetailsIntent(context))
                            else CaptureStatus.requestBatteryExemption(context)
                        }
                    }
                }
            }
        }

        // Backup: manual, restore, and the weekly automatic one.
        item {
            Column {
                SectionHeader(stringResource(R.string.settings_backup))
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        val current = settings
                        val lastBackup = current?.lastBackupMillis ?: 0L
                        val lastText = when {
                            backupBusy -> stringResource(R.string.backup_working)
                            lastBackup > 0L -> stringResource(R.string.backup_last, Fmt.fullDate(lastBackup))
                            else -> stringResource(R.string.backup_never)
                        }
                        NavRow(stringResource(R.string.backup_now), lastText) {
                            if (!backupBusy) createBackup.launch(BackupFiles.fileName(LocalDate.now()))
                        }
                        HairlineDivider()
                        NavRow(
                            stringResource(R.string.backup_restore),
                            stringResource(if (restoreBusy) R.string.restore_checking else R.string.backup_restore_desc),
                        ) {
                            if (!restoreBusy && !restoring) openBackup.launch(BackupManager.RESTORE_MIME_TYPES)
                        }
                        HairlineDivider()
                        val autoOn = current?.backupAutoEnabled ?: false
                        val hasFolder = current?.backupTreeUri?.isNotBlank() ?: false
                        SwitchRow(
                            stringResource(R.string.backup_auto), autoOn,
                            { on ->
                                when {
                                    !on -> {
                                        scope.launch { graph.settings.setBackupAutoEnabled(false) }
                                        BackupScheduler.cancel(context)
                                    }
                                    // The folder is picked once; switching on again reuses it.
                                    hasFolder -> scope.launch {
                                        graph.settings.setBackupAutoEnabled(true)
                                        BackupScheduler.schedule(context, restart = true)
                                    }
                                    else -> pickFolder.launch(null)
                                }
                            },
                            subtitle = stringResource(R.string.backup_auto_desc),
                        )
                        if (autoOn) {
                            HairlineDivider()
                            val folderName = current?.backupTreeName.orEmpty()
                            NavRow(stringResource(R.string.backup_folder), folderName.ifBlank { stringResource(R.string.backup_folder_unnamed) }) {
                                pickFolder.launch(null)
                            }
                        }
                        if (autoOn && (current?.backupAutoFailedMillis ?: 0L) > 0L) {
                            Text(
                                stringResource(R.string.backup_auto_failed),
                                style = DriftType.Label11, color = DriftColors.Orange,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                        Text(
                            stringResource(R.string.backup_not_encrypted),
                            style = DriftType.Label11, color = DriftColors.TextSecondary,
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                    }
                }
            }
        }

        // Feedback: motion, haptics and sound — each can be switched off.
        item {
            Column {
                SectionHeader(stringResource(R.string.settings_feedback))
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        SwitchRow(
                            stringResource(R.string.feedback_animations), settings?.feedbackAnimations ?: true,
                            { v -> scope.launch { graph.settings.setFeedbackAnimations(v) } },
                            subtitle = stringResource(R.string.feedback_animations_desc),
                        )
                        HairlineDivider()
                        SwitchRow(
                            stringResource(R.string.feedback_haptics), settings?.feedbackHaptics ?: true,
                            { v -> scope.launch { graph.settings.setFeedbackHaptics(v) } },
                            subtitle = stringResource(R.string.feedback_haptics_desc),
                        )
                        HairlineDivider()
                        SwitchRow(
                            stringResource(R.string.feedback_sound), settings?.feedbackSound ?: true,
                            { v -> scope.launch { graph.settings.setFeedbackSound(v) } },
                            subtitle = stringResource(R.string.feedback_sound_desc),
                        )
                    }
                }
            }
        }

        // Capture settings
        item {
            Column {
                SectionHeader(stringResource(R.string.settings_capture))
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        NavRow(stringResource(R.string.settings_sms_senders), settings?.smsSenders?.joinToString(", ") ?: "") { editSenders = true }
                        HairlineDivider()
                        NavRow(stringResource(R.string.settings_capture_apps), appLabels(settings?.notificationPackages.orEmpty())) { pickApps = true }
                        HairlineDivider()
                        NavRow(stringResource(R.string.settings_packages), settings?.notificationPackages?.joinToString(", ") ?: "") { editPackages = true }
                        HairlineDivider()
                        // Capture watchdog: a quiet daily check that capture still works.
                        SwitchRow(
                            stringResource(R.string.settings_watchdog), settings?.captureWatchdogEnabled ?: true,
                            { v -> scope.launch { graph.settings.setCaptureWatchdogEnabled(v) } },
                            subtitle = stringResource(R.string.settings_watchdog_desc),
                        )
                    }
                }
            }
        }

        // Exchange rates: no network — the user keeps them roughly up to date; they only feed the "≈" estimate.
        item {
            Column {
                SectionHeader(stringResource(R.string.settings_fx))
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        val fx = settings?.fxRates
                        Currencies.foreign.forEachIndexed { i, code ->
                            val rate = fx?.rateFor(code)
                            NavRow(currencyName(code), rate?.let { stringResource(R.string.settings_fx_rate, Fmt.moneyExact(it)) } ?: "") { editFx = code }
                            if (i < Currencies.foreign.lastIndex) HairlineDivider()
                        }
                        Text(
                            stringResource(R.string.settings_fx_desc),
                            style = DriftType.Label11, color = DriftColors.TextSecondary,
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                    }
                }
            }
        }

        // Weekly summary
        item {
            Column {
                SectionHeader(stringResource(R.string.settings_weekly))
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        SwitchRow(stringResource(R.string.settings_weekly_enabled), settings?.weeklySummaryEnabled ?: true, { v ->
                            scope.launch {
                                graph.settings.setWeeklyEnabled(v)
                                WeeklySummaryScheduler.schedule(context, graph.settings.current())
                            }
                        })
                        HairlineDivider()
                        val s = settings
                        val value = if (s != null) "${Fmt.dayName(context, DayOfWeek.of(s.weeklySummaryDay))} · ${Fmt.clock(s.weeklySummaryHour, s.weeklySummaryMinute)}" else ""
                        NavRow(stringResource(R.string.settings_weekly_desc), value) { editWeekly = true }
                        HairlineDivider()
                        SwitchRow(
                            stringResource(R.string.settings_work_summary), settings?.workSummaryEnabled ?: true,
                            { v ->
                                scope.launch {
                                    graph.settings.setWorkSummaryEnabled(v)
                                    WorkSummaryScheduler.schedule(context)
                                }
                            },
                            subtitle = stringResource(R.string.settings_work_summary_desc),
                        )
                    }
                }
            }
        }

        // Tracking start (PRD: statistics count from this date; default 1.12.2026)
        item {
            Column {
                SectionHeader(stringResource(R.string.settings_tracking))
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        val startText = settings?.let { Fmt.fullDate(LocalDate.ofEpochDay(it.trackingStartEpochDay)) } ?: ""
                        NavRow(stringResource(R.string.settings_tracking_start), startText) { editTrackingStart = true }
                        Text(
                            stringResource(R.string.settings_tracking_start_desc),
                            style = DriftType.Label11, color = DriftColors.TextSecondary,
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                    }
                }
            }
        }

        // Tools
        item {
            Column {
                SectionHeader(stringResource(R.string.settings_tools))
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        NavRow(stringResource(R.string.settings_budget_screen), stringResource(R.string.settings_budget_screen_desc), onOpenBudget)
                        HairlineDivider()
                        NavRow(stringResource(R.string.settings_calibration), stringResource(R.string.settings_calibration_desc), onOpenCalibration)
                        HairlineDivider()
                        NavRow(stringResource(R.string.settings_debug_log), stringResource(R.string.settings_debug_log_desc), onOpenDebug)
                        HairlineDivider()
                        NavRow(stringResource(R.string.settings_all_transactions), stringResource(R.string.tx_export_csv), onOpenAll)
                    }
                }
            }
        }

        // Categories: add, rename, delete.
        item { CategoriesSection() }

        // Learned rules
        item {
            Column {
                SectionHeader(stringResource(R.string.settings_learned_rules))
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        val learned = rules.filter { it.origin == Origin.LEARNED }
                        if (learned.isEmpty()) EmptyNote(stringResource(R.string.settings_no_learned_rules))
                        learned.forEachIndexed { i, r ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(r.keyword, style = DriftType.RowTitle, color = DriftColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(stringResource(R.string.settings_rule_arrow), style = DriftType.Label12, color = DriftColors.TextDim)
                                Text(categoryName(r.categoryId), style = DriftType.Label12, color = DriftColors.Lime)
                                Text(
                                    stringResource(R.string.delete), style = DriftType.Link12, color = DriftColors.Orange,
                                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { graph.deleteLearnedRuleWithUndo(r) }.padding(4.dp),
                                )
                            }
                            if (i < learned.lastIndex) HairlineDivider()
                        }
                    }
                }
            }
        }

        // Update + version
        item {
            Column {
                SectionHeader(stringResource(R.string.settings_update))
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        NavRow(
                            stringResource(R.string.settings_check_update),
                            updateStatus ?: stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                        ) {
                            updateStatus = context.getString(R.string.settings_checking)
                            scope.launch {
                                when (val r = graph.updateChecker.check()) {
                                    is UpdateChecker.Result.Available -> { updateStatus = null; updateController.show(r.manifest) }
                                    UpdateChecker.Result.UpToDate -> updateStatus = context.getString(R.string.settings_up_to_date)
                                    is UpdateChecker.Result.Error -> updateStatus = context.getString(R.string.settings_update_error, context.getString(r.failure.textRes()))
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }

    val s = settings
    if (editSenders && s != null) {
        // An empty list is a choice: it switches SMS capture off (the link in the dialog brings the defaults back).
        ListEditDialog(stringResource(R.string.settings_sms_senders), stringResource(R.string.settings_sms_senders_desc), s.smsSenders, Settings.DEFAULT_SMS_SENDERS, { editSenders = false }) {
            scope.launch { graph.settings.setSmsSenders(it) }; editSenders = false
        }
    }
    if (editPackages && s != null) {
        ListEditDialog(stringResource(R.string.settings_packages), stringResource(R.string.settings_packages_desc), s.notificationPackages, Settings.DEFAULT_PACKAGES, { editPackages = false }) {
            scope.launch { graph.settings.setNotificationPackages(it) }; editPackages = false
        }
    }
    if (pickApps && s != null) {
        CaptureAppsDialog(s.notificationPackages, { pickApps = false }) {
            scope.launch { graph.settings.setNotificationPackages(it) }; pickApps = false
        }
    }
    if (editWeekly && s != null) {
        WeeklyDialog(s, onDismiss = { editWeekly = false }) { day, hour, minute ->
            scope.launch {
                graph.settings.setWeeklySummary(day, hour, minute)
                WeeklySummaryScheduler.schedule(context, graph.settings.current())
            }
            editWeekly = false
        }
    }
    val fxCode = editFx
    if (fxCode != null && s != null) {
        FxRateDialog(fxCode, s.fxRates.rateFor(fxCode) ?: 0L, onDismiss = { editFx = null }) { agorot ->
            val rates = when (fxCode) {
                Currencies.USD -> s.fxRates.copy(usdAgorot = agorot)
                Currencies.EUR -> s.fxRates.copy(eurAgorot = agorot)
                else -> s.fxRates.copy(gbpAgorot = agorot)
            }
            scope.launch { graph.settings.setFxRates(rates) }
            editFx = null
        }
    }
    if (editTrackingStart && s != null) {
        TrackingStartDialog(LocalDate.ofEpochDay(s.trackingStartEpochDay), onDismiss = { editTrackingStart = false }) { date ->
            scope.launch { graph.settings.setTrackingStart(date.toEpochDay()) }
            editTrackingStart = false
        }
    }

    // Restore, step 2: the backup was read and checked; nothing is replaced before this confirmation.
    val ready = restoreReady
    if (ready != null) {
        DriftDialog(
            title = stringResource(R.string.backup_restore),
            onDismiss = {
                if (!restoring) {
                    restoreReady = null
                    graph.scope.launch { graph.backup.discardPreparedRestore() }
                }
            },
            confirmText = stringResource(R.string.restore_confirm_action),
            onConfirm = {
                if (!restoring) {
                    restoring = true
                    // On success the app process is restarted from inside restore(); it returns only on failure.
                    graph.scope.launch {
                        val ok = graph.backup.restore(ready)
                        if (!ok) {
                            restoring = false
                            restoreReady = null
                            restoreError = context.getString(R.string.restore_failed)
                        }
                    }
                }
            },
            dismissText = stringResource(R.string.cancel),
            confirmEnabled = !restoring,
        ) {
            Text(
                stringResource(R.string.restore_confirm_text, Fmt.fullDate(ready.meta.createdAt), Fmt.time(ready.meta.createdAt)),
                style = DriftType.Body, color = DriftColors.Text,
            )
            Text(
                stringResource(if (restoring) R.string.restore_working else R.string.restore_confirm_note),
                style = DriftType.Label12, color = DriftColors.TextSecondary,
            )
        }
    }
    val restoreProblem = restoreError
    if (restoreProblem != null) {
        DriftDialog(
            title = stringResource(R.string.backup_restore),
            onDismiss = { restoreError = null },
            confirmText = stringResource(R.string.ok),
            onConfirm = { restoreError = null },
        ) {
            Text(restoreProblem, style = DriftType.Body, color = DriftColors.TextSecondary)
        }
    }
}

/** Edits the tracking start as plain "day.month.year" text (no English month names, like the shift date). */
@Composable
private fun TrackingStartDialog(current: LocalDate, onDismiss: () -> Unit, onSave: (LocalDate) -> Unit) {
    var text by remember { mutableStateOf(current.toFieldText()) }
    val parsed = parseDate(text)
    DriftDialog(
        stringResource(R.string.settings_tracking_start), onDismiss, stringResource(R.string.save),
        onConfirm = { parsed?.let(onSave) },
        dismissText = stringResource(R.string.cancel), confirmEnabled = parsed != null,
    ) {
        DateField(text, { text = it }, stringResource(R.string.settings_tracking_start_date), errorText = stringResource(R.string.date_invalid))
        Text(stringResource(R.string.settings_tracking_start_desc), style = DriftType.Label12, color = DriftColors.TextSecondary)
    }
}

@Composable
private fun currencyName(code: String): String = stringResource(
    when (code) {
        Currencies.USD -> R.string.fx_usd
        Currencies.EUR -> R.string.fx_eur
        else -> R.string.fx_gbp
    },
)

/** Edits one exchange rate: how many shekels one unit of the currency costs. */
@Composable
private fun FxRateDialog(code: String, currentAgorot: Long, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    var text by remember { mutableStateOf(if (currentAgorot > 0L) Fmt.fieldAmount(currentAgorot) else "") }
    val value = AmountInput.parse(text)
    val valid = value != null && value > 0.0
    val focus = remember { FocusRequester() }
    val confirm: () -> Unit = { if (value != null && value > 0.0) onSave(com.tamir.drift.data.repo.Money.toAgorot(value)) }
    DriftDialog(
        currencyName(code), onDismiss, stringResource(R.string.save),
        onConfirm = confirm,
        dismissText = stringResource(R.string.cancel), confirmEnabled = valid,
    ) {
        DriftTextField(
            text, { text = it }, stringResource(R.string.settings_fx_field), keyboardType = KeyboardType.Decimal,
            isError = text.isNotBlank() && !valid,
            supporting = if (text.isNotBlank() && !valid) stringResource(R.string.add_invalid_amount) else null,
            imeAction = ImeAction.Done, onImeAction = confirm, focusRequester = focus, selectAllOnFocus = true,
        )
        FocusOnOpen(focus)
        Text(stringResource(R.string.settings_fx_desc), style = DriftType.Label12, color = DriftColors.TextSecondary)
    }
}

@Composable
private fun categoryName(id: String): String {
    val graph = LocalAppGraph.current
    val cats by graph.categories.categoryMap.collectAsStateWithLifecycle(initialValue = emptyMap())
    return cats[id]?.name ?: id
}

@Composable
private fun PermissionRow(title: String, subtitle: String, granted: Boolean, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = DriftType.RowTitle, color = DriftColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = DriftType.Label11, color = DriftColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(
            if (granted) stringResource(R.string.settings_granted) else stringResource(R.string.settings_missing),
            style = DriftType.Percent11, color = if (granted) DriftColors.Teal else DriftColors.Orange,
        )
        Text(
            if (granted) stringResource(R.string.settings_open) else stringResource(R.string.settings_grant),
            style = DriftType.Link12, color = DriftColors.Lime,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onOpen).padding(6.dp),
        )
    }
}

@Composable
private fun NavRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = DriftType.RowTitle, color = DriftColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (value.isNotBlank()) Text(value, style = DriftType.Label11, color = DriftColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(stringResource(R.string.settings_rule_arrow), style = DriftType.Label12, color = DriftColors.TextDim)
    }
}

@Composable
private fun ListEditDialog(title: String, hint: String, current: Set<String>, defaults: Set<String>, onDismiss: () -> Unit, onSave: (Set<String>) -> Unit) {
    var text by remember { mutableStateOf(current.joinToString(", ")) }
    val focus = remember { FocusRequester() }
    DriftDialog(title, onDismiss, stringResource(R.string.save), onConfirm = {
        onSave(text.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet())
    }, dismissText = stringResource(R.string.cancel)) {
        DriftTextField(text, { text = it }, hint, singleLine = false, minLines = 2, focusRequester = focus)
        // An empty list opens ready for typing; a filled one is left as it is.
        FocusOnOpen(focus, enabled = current.isEmpty())
        // Saving the list empty switches this source off; this link fills the built-in values back in.
        Text(
            stringResource(R.string.settings_list_defaults), style = DriftType.Link12, color = DriftColors.Lime,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { text = defaults.joinToString(", ") }.padding(vertical = 6.dp),
        )
    }
}

@Composable
private fun WeeklyDialog(s: Settings, onDismiss: () -> Unit, onSave: (Int, Int, Int) -> Unit) {
    val context = LocalContext.current
    var day by remember { mutableIntStateOf(s.weeklySummaryDay) }
    var time by remember { mutableStateOf(Fmt.clock(s.weeklySummaryHour, s.weeklySummaryMinute)) }
    // The same typed forms as a shift's times: "1730" / "930" / "9" / "17.30" / "17:30".
    val minuteOfDay: Int? = ShiftCalculator.parseClock(time)
    val confirm: () -> Unit = { if (minuteOfDay != null) onSave(day, minuteOfDay / 60, minuteOfDay % 60) }
    DriftDialog(
        stringResource(R.string.settings_weekly), onDismiss, stringResource(R.string.save),
        onConfirm = confirm,
        dismissText = stringResource(R.string.cancel), confirmEnabled = minuteOfDay != null,
    ) {
        // Sunday first (Israeli week).
        val days = listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)
        ChoiceRow(days.map { it.value.toString() to Fmt.dayName(context, it) }, day.toString(), onSelect = { day = it.toInt() })
        DriftTextField(
            time, { time = it }, stringResource(R.string.settings_time), keyboardType = KeyboardType.Number, placeholder = "09:00",
            isError = time.isNotBlank() && minuteOfDay == null,
            supporting = if (time.isNotBlank() && minuteOfDay == null) stringResource(R.string.shift_invalid_time) else null,
            imeAction = ImeAction.Done, onImeAction = confirm,
            // Shown as HH:mm once the field is left.
            onFocusLost = { ShiftCalculator.normalizeClock(time)?.let { time = it } },
        )
    }
}

private fun appDetailsIntent(context: Context) =
    Intent(SysSettings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${context.packageName}"))

private fun Context.startActivitySafely(intent: Intent) {
    runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** The names of the chosen apps as the launcher shows them; a package that is not installed keeps its package name. */
@Composable
private fun appLabels(packages: Set<String>): String {
    val context = LocalContext.current
    return remember(packages) {
        val pm = context.packageManager
        packages.map { pkg ->
            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        }.sorted().joinToString(", ")
    }
}
