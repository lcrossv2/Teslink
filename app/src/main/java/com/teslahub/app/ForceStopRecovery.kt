package com.teslahub.app

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import org.json.JSONObject

/** Explicitly opted-in, USB-provisioned recovery of our own previously approved service only. */
object ForceStopRecovery {
    private var inspectedThisProcess = false
    private var installedAt: Long? = null
    private fun store(c: Context) = c.getSharedPreferences("teslahub_recovery", Context.MODE_PRIVATE)
    fun enabled(c: Context) = store(c).getBoolean("enabled", false)
    fun permissionGranted(c: Context) = c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
    private fun priorApproval(c: Context): Boolean = HubPreferences(c).let {
        (it.hotspotAutomationApproved || it.headunitAssistanceApproved) &&
            c.getSharedPreferences("teslahub_assistance", Context.MODE_PRIVATE).getLong("lastConnectedAt", 0) >= installationTime(c)
    }
    @Suppress("DEPRECATION")
    private fun installationTime(c: Context): Long = installedAt ?: try {
        c.packageManager.getPackageInfo(c.packageName, 0).firstInstallTime.also { installedAt = it }
    } catch (_: Exception) { Long.MAX_VALUE } // Restored backup history is not approval on a new installation.
    private fun latestExit(c: Context): ForceStopRecoveryPolicy.Exit? {
        if (Build.VERSION.SDK_INT < 30) return null
        return c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(c.packageName, 0, 8)
            .filter { it.processName == c.packageName }.maxByOrNull { it.timestamp }?.let {
                ForceStopRecoveryPolicy.Exit(it.timestamp, it.reason == ApplicationExitInfo.REASON_USER_REQUESTED, it.description)
            }
    }

    /** Called only from the foreground launcher, once per process; never a background watchdog. */
    fun onForeground(c: Context) {
        if (inspectedThisProcess) return
        inspectedThisProcess = true
        val prefs = store(c)
        try {
            val exit = latestExit(c)
            val component = ComponentName(c, HotspotAccessibilityService::class.java)
            val current = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            val global = Settings.Secure.getInt(c.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
            val decision = ForceStopRecoveryPolicy.decide(enabled(c), prefs.getLong("enabledAt", 0), prefs.getLong("handledExitAt", 0),
                exit, c.packageName, priorApproval(c), global && RecoveryServiceList.contains(current, component.flattenToString(), component.flattenToShortString()), permissionGranted(c))
            // Persist consumption BEFORE any write. A crash, explicit permission change or
            // another ordinary launch must never replay the same force-stop recovery.
            if (exit != null && exit.at > prefs.getLong("handledExitAt", 0) &&
                !prefs.edit().putLong("handledExitAt", exit.at).commit()) {
                result(c, "Could not save recovery state; restore assistance manually"); return
            }
            when (decision) {
                ForceStopRecoveryPolicy.Decision.RESTORE -> {
                    // Re-read immediately before merging, after the durable exit marker.
                    val latest = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                    val latestGlobal = Settings.Secure.getInt(c.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
                    val proposed = RecoveryServiceList.restore(latest, component.flattenToString(), component.flattenToShortString(), latestGlobal)
                    if (proposed == null) { result(c, "Accessibility is globally off with other services configured; restore manually"); return }
                    if (proposed != latest && !Settings.Secure.putString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, proposed) ||
                        !latestGlobal && !Settings.Secure.putInt(c.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)) {
                        result(c, "Android rejected recovery; restore assistance manually"); return
                    }
                    prefs.edit().putLong("lastRecoveryRequestedAt", System.currentTimeMillis()).apply()
                    result(c, "Recovery requested after force-stop") // READY still requires Android's actual service connection.
                }
                ForceStopRecoveryPolicy.Decision.USB_PERMISSION_REQUIRED -> result(c, "USB permission required; restore assistance manually for this launch")
                ForceStopRecoveryPolicy.Decision.APPROVAL_REQUIRED -> result(c, "Enable Drive assistance once in Android before using recovery")
                ForceStopRecoveryPolicy.Decision.ALREADY_ENABLED -> result(c, "Drive assistance was already enabled")
                else -> Unit
            }
        } catch (_: Exception) { result(c, "Recovery unavailable; restore assistance manually") }
    }
    private fun result(c: Context, value: String) {
        store(c).edit().putString("lastResult", value).putLong("lastCheckedAt", System.currentTimeMillis()).apply()
        DriveEvents.changed(c)
    }
    private fun setEnabled(c: Context, value: Boolean): Boolean {
        val baseline = try { latestExit(c)?.at ?: 0 } catch (_: Exception) { System.currentTimeMillis() }
        return store(c).edit().putBoolean("enabled", value).putLong("enabledAt", System.currentTimeMillis())
            .putLong("handledExitAt", baseline).putString("lastResult", if (value) "Ready for the next force-stop after USB setup" else "Recovery off").commit()
    }
    fun configure(a: Activity, changed: () -> Unit = {}) {
        if (enabled(a)) {
            if (setEnabled(a, false)) Toast.makeText(a, "Recovery off. Use USB permission setup to revoke its system permission.", Toast.LENGTH_LONG).show()
            changed(); return
        }
        if (Build.VERSION.SDK_INT < 30) { Toast.makeText(a, "Recovery requires Android 11 or newer", Toast.LENGTH_LONG).show(); return }
        AlertDialog.Builder(a).setTitle("Optional force-stop recovery")
            .setMessage("When you reopen Teslink after a recognized force-stop, restore only its previously approved Drive assistance. Enable the service once yourself in Android first.\n\nRequires a one-time USB grant of WRITE_SECURE_SETTINGS. Android grants broad secure-settings access; this feature uses it only for Teslink's own service. It adds no background polling.\n\nOrdinary manual permission changes are not a recovery trigger. Turning recovery off stops its use; revoke the USB permission separately to remove that access.")
            .setNegativeButton("Cancel", null).setPositiveButton("Enable recovery") { _, _ ->
                if (!setEnabled(a, true)) Toast.makeText(a, "Could not save recovery preference", Toast.LENGTH_LONG).show()
                changed()
            }.show()
    }
    fun usbSetup(a: Activity) {
        val grant = "adb shell pm grant ${a.packageName} android.permission.WRITE_SECURE_SETTINGS"
        val revoke = "adb shell pm revoke ${a.packageName} android.permission.WRITE_SECURE_SETTINGS"
        fun copy(command: String) {
            a.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Teslink USB permission", command))
            Toast.makeText(a, "Command copied", Toast.LENGTH_SHORT).show()
        }
        AlertDialog.Builder(a).setTitle("USB recovery permission")
            .setMessage("Connect an unlocked phone to your computer with USB debugging approved. Run the grant command once, then enable recovery here. Reinstalling the app or revoking this permission requires setup again.\n\nGrant:\n$grant\n\nRevoke:\n$revoke\n\nAfter revoking, recovery cannot restore assistance. Normal manual Accessibility setup remains available.")
            .setPositiveButton("Copy grant") { _, _ -> copy(grant) }
            .setNeutralButton("Copy revoke") { _, _ -> copy(revoke) }.setNegativeButton("Close", null).show()
    }
    fun status(c: Context): String = when {
        !enabled(c) -> "Off · manual Accessibility recovery"
        !permissionGranted(c) -> "USB permission required"
        !priorApproval(c) -> "Enable Drive assistance once in Android first"
        else -> store(c).getString("lastResult", "Ready for the next force-stop").orEmpty().let {
            if (it == "Recovery requested after force-stop" && DriveAssistance.state(c) == DriveAssistanceState.READY)
                "Drive assistance restored after force-stop" else it
        }
    }
    fun snapshot(c: Context): JSONObject = JSONObject().put("enabled", enabled(c)).put("usbPermissionGranted", permissionGranted(c))
        .put("priorAndroidApprovalRecorded", priorApproval(c)).put("status", status(c))
        .put("handledExitAt", store(c).getLong("handledExitAt", 0))
        .put("lastRecoveryRequestedAt", store(c).getLong("lastRecoveryRequestedAt", 0))
}
