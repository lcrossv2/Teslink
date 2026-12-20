package com.teslahub.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import org.json.JSONObject

/** Standard permission metadata and human recovery; optional USB recovery is isolated separately. */
object DriveAssistance {
    const val REPAIR = "repair_drive_assistance"
    private var recoveryDialog: java.lang.ref.WeakReference<android.app.Dialog>? = null
    fun enabledInAndroid(context: Context): Boolean? = try {
        val component = ComponentName(context, HotspotAccessibilityService::class.java)
        context.getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { ComponentName.unflattenFromString(it.id) == component }
    } catch (_: Exception) { null }
    fun state(context: Context, approved: Boolean = true) = DriveAssistanceState.resolve(
        approved, enabledInAndroid(context), HotspotController.service != null)
    fun needed(context: Context) = HubPreferences(context).let {
        (it.autoHotspotEnabled || it.automaticHotspotOwned) && !HotspotController.available(context) ||
            (it.manageHeadunitServer || it.headunitServerOwned) && !HeadunitServerController.available(context)
    }
    fun neededDetail(context: Context): String? = HubPreferences(context).let {
        if ((it.autoHotspotEnabled || it.automaticHotspotOwned) && !HotspotController.available(context))
            problem(context, it.hotspotAutomationApproved)
        else problem(context, it.headunitAssistanceApproved)
    }
    fun problem(context: Context, approved: Boolean = true): String? = when (state(context, approved)) {
        DriveAssistanceState.APPROVAL_REQUIRED -> "Approve Settings assistance in Teslink setup"
        DriveAssistanceState.DISABLED -> "Drive assistance is off in Android Accessibility settings"
        DriveAssistanceState.DISCONNECTED -> "Drive assistance is enabled but disconnected · open Accessibility settings to reconnect"
        DriveAssistanceState.UNKNOWN -> "Drive assistance status unavailable · check Accessibility settings"
        DriveAssistanceState.READY -> null
    }
    fun repair(activity: Activity) {
        val prefs = HubPreferences(activity)
        when {
            prefs.manageHeadunitServer && !prefs.headunitAssistanceApproved -> HeadunitServerController.setup(activity)
            prefs.autoHotspotEnabled && !prefs.hotspotAutomationApproved -> HotspotController.setup(activity)
            else -> openSettings(activity)
        }
    }
    fun openSettings(activity: Activity) {
        val instruction = if (enabledInAndroid(activity) == true)
            "Open Teslink · Drive assistance. If enabled but disconnected, switch it off and on, approving Android's warning yourself."
        else "Open downloaded apps/services → Teslink · Drive assistance → enable and approve Android's warning yourself."
        val dialog = AlertDialog.Builder(activity).setTitle("Restore Drive assistance")
            .setMessage("$instruction\n\nReturn to Teslink afterward. If your Tesla is still connected, enabled automatic actions will retry when the service connects.\n\nForce-stop removes this Android grant. Optional USB recovery is available in Setup & support; otherwise restore access here. Check app battery/background settings for other interruptions.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Open Accessibility") { _, _ ->
                try { activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                catch (_: Exception) { Toast.makeText(activity, "Open phone Settings → Accessibility", Toast.LENGTH_LONG).show() }
            }.create()
        recoveryDialog = java.lang.ref.WeakReference(dialog); dialog.show()
    }
    fun manualStartOptions(activity: Activity) {
        val dialog = AlertDialog.Builder(activity).setTitle("Android Auto needs its server")
            .setMessage("${problem(activity, HubPreferences(activity).headunitAssistanceApproved) ?: "Settings assistance is unavailable"}.\n\nRestore assistance for managed startup, or use Android Auto's server manually for this session. Hotspot can be changed separately in phone Settings.")
            .setPositiveButton("Restore assistance") { _, _ -> repair(activity) }
            .setNeutralButton("Use manual server") { _, _ -> manualServer(activity) }
            .setNegativeButton("Cancel", null).create()
        recoveryDialog = java.lang.ref.WeakReference(dialog); dialog.show()
    }
    fun manualServer(activity: Activity) {
        AlertDialog.Builder(activity).setTitle("Manual Android Auto")
            .setMessage("1. Open Android Auto settings → three-dot menu → Iniciar serv. unid. principal.\n2. Return here → Manual server options → Start receiver.\n\nThis session skips Settings assistance. You must stop the headunit server manually after use. Your automatic preferences stay saved.")
            .setPositiveButton("Android Auto settings") { _, _ -> AndroidAutoController.openAndroidAutoSettings(activity) }
            .setNeutralButton("Start receiver") { _, _ -> AndroidAutoController.startPhoneReceiver(activity, prepareServer = false) }
            .setNegativeButton("Cancel", null).show()
    }
    fun lifecycle(context: Context, connected: Boolean, reason: String) {
        if (connected) { recoveryDialog?.get()?.dismiss(); recoveryDialog = null }
        context.getSharedPreferences("teslahub_assistance", Context.MODE_PRIVATE).edit()
            .putLong(if (connected) "lastConnectedAt" else "lastDisconnectedAt", System.currentTimeMillis())
            .putString("lastEvent", reason).apply()
    }
    fun snapshot(context: Context): JSONObject {
        val prefs = HubPreferences(context)
        val history = context.getSharedPreferences("teslahub_assistance", Context.MODE_PRIVATE)
        return JSONObject().put("state", state(context).name).put("enabledInAndroid", enabledInAndroid(context) ?: JSONObject.NULL)
            .put("serviceConnected", HotspotController.service != null)
            .put("hotspotApproved", prefs.hotspotAutomationApproved).put("headunitApproved", prefs.headunitAssistanceApproved)
            .put("lastConnectedAt", history.getLong("lastConnectedAt", 0).takeIf { it > 0 } ?: JSONObject.NULL)
            .put("lastDisconnectedAt", history.getLong("lastDisconnectedAt", 0).takeIf { it > 0 } ?: JSONObject.NULL)
            .put("lastEvent", history.getString("lastEvent", "Not recorded before 1.0.2"))
    }
    fun observe(context: Context, changed: () -> Unit): AutoCloseable {
        // Notifications from Settings; no recurring timer or Accessibility screen inspection.
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { changed() }
        }
        context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer)
        context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ACCESSIBILITY_ENABLED), false, observer)
        return AutoCloseable { context.contentResolver.unregisterContentObserver(observer) }
    }
}
