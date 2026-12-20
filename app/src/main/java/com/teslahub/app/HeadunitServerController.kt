package com.teslahub.app

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import org.json.JSONObject

/** Uses the same permission-protected service as hotspot assistance, with separate consent. */
object HeadunitServerController {
    internal var detail = "Headunit server control is manual"
    fun available(context: Context) = DriveAssistance.state(context, HubPreferences(context).headunitAssistanceApproved) == DriveAssistanceState.READY
    fun setup(activity: Activity, done: () -> Unit = {}) {
        AlertDialog.Builder(activity).setTitle("Manage Android Auto's server")
            .setMessage("Teslink will briefly open Android Auto Settings and use only its headunit-server start/stop menu. The server stays on during Android Auto, then stops after the receiver closes. A server already started manually stays under your control.\n\nThis uses the same Drive assistance service as hotspot control. It checks only the settings screen during the action, does not collect screen content, does not operate Waze or Spotify, and needs an unlocked phone. You can turn this feature off here. Android Auto developer settings must already be enabled.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Enable assistance") { _, _ ->
                HubPreferences(activity).apply { headunitAssistanceApproved = true; manageHeadunitServer = true }
                if (HotspotController.service == null) activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                done(); DriveEvents.changed(activity)
            }.show()
    }
    fun start(context: Context, automatic: Boolean, done: (String?) -> Unit) {
        val prefs = HubPreferences(context)
        if (!prefs.manageHeadunitServer) { done(null); return }
        val problem = when {
            !available(context) -> DriveAssistance.problem(context, prefs.headunitAssistanceApproved)
            HotspotController.busy -> "Settings assistance is busy; try again"
            context.getSystemService(KeyguardManager::class.java).isKeyguardLocked -> "Unlock the phone to start Android Auto's server"
            else -> null
        }
        if (problem != null) { detail = problem; done(problem); return }
        if (prefs.headunitServerOwned) prefs.headunitServerAutomatic = automatic
        HotspotController.service!!.requestHeadunit(true, automatic, done)
    }
    fun stopOwned(context: Context, done: (String?) -> Unit) {
        val prefs = HubPreferences(context)
        if (!prefs.headunitServerOwned) { done(null); return }
        val problem = when {
            !available(context) -> "Headunit server cleanup pending · enable Drive assistance or stop it manually"
            context.getSystemService(KeyguardManager::class.java).isKeyguardLocked -> "Headunit server cleanup pending · unlock your phone"
            HotspotController.busy -> "Settings assistance is busy; cleanup will retry"
            else -> null
        }
        if (problem != null) { detail = problem; done(problem); return }
        HotspotController.service!!.requestHeadunit(false, false, done)
    }
    fun snapshot(context: Context) = JSONObject().put("managed", HubPreferences(context).manageHeadunitServer)
        .put("assistanceReady", available(context)).put("owned", HubPreferences(context).headunitServerOwned).put("detail", label(context))
    fun label(context: Context): String = when {
        !HubPreferences(context).manageHeadunitServer -> "Headunit server control is manual"
        !available(context) -> DriveAssistance.problem(context, HubPreferences(context).headunitAssistanceApproved).orEmpty()
        detail == "Headunit server control is manual" -> "Server starts with Android Auto"
        else -> detail
    }
}
