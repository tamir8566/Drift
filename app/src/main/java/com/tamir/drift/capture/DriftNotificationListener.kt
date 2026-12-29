package com.tamir.drift.capture

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.tamir.drift.data.settings.Settings
import com.tamir.drift.di.AppGraph
import com.tamir.drift.domain.model.TransactionSource
import com.tamir.drift.domain.parser.EmailReceiptParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Captures payment notifications: Google Pay / Google Wallet, and bank or card apps (Pepper). Only packages from the
 * configurable list are considered; title and body are joined with a newline for the parser.
 */
class DriftNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return
        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val combined = listOf(title, text).filter { it.isNotBlank() }.joinToString("\n")
        if (combined.isBlank()) return
        val postTime = sbn.postTime

        scope.launch {
            val graph = AppGraph.get(applicationContext)
            // Group summaries repeat the children; skip them.
            if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return@launch
            // A receipt email from the daily email check: read whatever the package list says.
            if (pkg == BankApps.GMAIL_PACKAGE) {
                if (EmailReceiptParser.isReceipt(combined)) graph.captureProcessor.processEmailReceipt(pkg, combined, postTime)
                return@launch
            }
            val packages = graph.settings.current().notificationPackages
            if (pkg !in packages) return@launch
            // Money received through bit or PayBox is not an expense.
            if (BankApps.isWallet(applicationContext, pkg) && BankApps.isIncomingTransfer(combined)) return@launch
            // Google's wallet apps are Google Pay; any other listed app is a bank / card app.
            val source = if (pkg in Settings.DEFAULT_PACKAGES) TransactionSource.GPAY else TransactionSource.BANK
            graph.captureProcessor.process(source, pkg, combined, postTime)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
