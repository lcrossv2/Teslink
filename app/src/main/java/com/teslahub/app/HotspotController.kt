package com.teslahub.app

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings

/** Same-app, explicitly approved Settings assistance. No exported command channel. */
object HotspotController {
    internal var service: HotspotAccessibilityService? = null
    val busy: Boolean get() = service?.busy == true
    // Readiness comes from Android's actual permission-protected connection.
    // UI automation tools can temporarily suppress/unbind Accessibility services.
    fun available(context: Context): Boolean = DriveAssistance.state(context, HubPreferences(context).hotspotAutomationApproved) == DriveAssistanceState.READY
    fun setup(activity: Activity) {
        AlertDialog.Builder(activity).setTitle("Optional hotspot assistance")
            .setMessage("Teslink briefly opens the phone's Settings and changes only the main hotspot switch on supported OPPO/ColorOS or experimental Portuguese Xiaomi/HyperOS layouts. Unknown layouts require manual control. It stays idle otherwise, does not collect screen content and cannot unlock the phone.\n\nEnable Teslink · Drive assistance in Accessibility settings. This approves hotspot assistance only; Android Auto settings assistance has a separate opt-in.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Open Accessibility settings") { _, _ ->
                HubPreferences(activity).hotspotAutomationApproved = true
                activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }.show()
    }
    fun request(context: Context, enable: Boolean, automatic: Boolean, done: (String?) -> Unit = {}) {
        val prefs = HubPreferences(context)
        if (automatic && !enable && !prefs.automaticHotspotOwned) { done(null); return }
        val error = when {
            !available(context) -> DriveAssistance.problem(context, prefs.hotspotAutomationApproved)
            context.getSystemService(KeyguardManager::class.java).isKeyguardLocked -> "Unlock the phone to change its hotspot"
            automatic && enable && (!prefs.automationEnabled || !prefs.autoHotspotEnabled || !HubRuntime.carConnected || prefs.suppressed(DriveActionGate.Action.HOTSPOT)) -> "Hotspot start cancelled"
            else -> null
        }
        if (error != null) { HubRuntime.hotspotDetail = error; DriveEvents.changed(context); done(error); return }
        service!!.request(enable, automatic, done)
    }
    fun cancelAutomaticStart() { service?.cancelAutomaticStart() }
    fun manual(activity: Activity, on: Boolean) {
        val prefs = HubPreferences(activity)
        if (!on && (HubRuntime.carConnected || HubRuntime.shutdownAtElapsedMillis != null)) {
            prefs.suppress(DriveActionGate.Action.HOTSPOT)
            cancelAutomaticStart()
        }
        // A manual request takes ownership, including a trip through OEM Settings.
        prefs.automaticHotspotOwned = false
        if (available(activity)) { request(activity, on, false); return }
        HubRuntime.hotspotDetail = DriveAssistance.problem(activity, HubPreferences(activity).hotspotAutomationApproved).orEmpty()
        android.widget.Toast.makeText(activity, "Drive assistance unavailable. Turn Personal Hotspot ${if (on) "on" else "off"} in Settings.", android.widget.Toast.LENGTH_LONG).show()
        try { activity.startActivity(HotspotAssistance.settingsIntent(activity)) } catch (_: Exception) { DriveEvents.changed(activity) }
    }
    fun stopAutomatic(context: Context) {
        // Serialize both cleanup tasks even when the Bluetooth monitor has been disabled.
        if (busy) { stopPendingContext = context.applicationContext; return }
        request(context, false, true)
    }
    private var stopPendingContext: Context? = null
    internal fun settingsFinished() {
        if (busy) return
        val context = stopPendingContext ?: return
        stopPendingContext = null
        val prefs = HubPreferences(context)
        if (!prefs.automationEnabled || !prefs.autoHotspotEnabled || !HubRuntime.carConnected)
            request(context, false, true)
    }
    fun label(context: Context): String = when {
        service?.busy == true -> HubRuntime.hotspotDetail
        !available(context) -> DriveAssistance.problem(context, HubPreferences(context).hotspotAutomationApproved).orEmpty()
        HubRuntime.hotspotDetail == "Hotspot is off" -> "Last confirmed off in Settings"
        HubRuntime.hotspotDetail == "Hotspot is on" -> "Last confirmed on in Settings"
        HubPreferences(context).automaticHotspotOwned -> "Started automatically for this Tesla"
        else -> HubRuntime.hotspotDetail.takeIf { it.startsWith("Unlock") || it.contains("could not") }
            ?: "Manual control available"
    }
}
