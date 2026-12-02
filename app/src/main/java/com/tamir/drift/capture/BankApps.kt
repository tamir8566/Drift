package com.tamir.drift.capture

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Finds bank and card apps installed on the phone, so their payment notifications can be
 * captured. Package names of these apps are not published anywhere reliable, so the apps are
 * recognised by their visible name instead. The manifest declares a `<queries>` entry for
 * launcher apps; without it Android 11+ hides the other apps.
 */
object BankApps {

    /** An installed app the user can pick: its package and its name as the launcher shows it. */
    data class InstalledApp(val packageName: String, val label: String)

    /** Names (lower case) that mark an app as a bank / card app whose notifications report payments. */
    private val BANK_NAMES = listOf("pepper", "פפר")

    /** Pepper's investing app reports trades, not card payments. */
    private val NOT_PAYMENTS = listOf("invest", "השקעות")

    /** Every app with a launcher icon, sorted by name. Never throws. */
    fun launcherApps(context: Context): List<InstalledApp> = runCatching {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }.getOrDefault(emptyList())

    /** The packages of installed apps whose name says they are one of [BANK_NAMES]. */
    fun findInstalled(context: Context): Set<String> =
        launcherApps(context)
            .filter { app ->
                val name = app.label.lowercase()
                BANK_NAMES.any { it in name } && NOT_PAYMENTS.none { it in name }
            }
            .map { it.packageName }
            .toSet()
}
