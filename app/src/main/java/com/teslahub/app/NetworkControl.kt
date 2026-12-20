package com.teslahub.app

import android.content.Context
import android.content.Intent
import android.net.VpnService

object NetworkControl {
    const val SETTINGS_CHANGED = "com.teslahub.app.SETTINGS_CHANGED"
    fun settingsChanged(context: Context) {
        val prefs = HubPreferences(context)
        if (prefs.automationEnabled) {
            try { context.startForegroundService(Intent(context, AutomationService::class.java).setAction(SETTINGS_CHANGED)) }
            catch (e: Exception) { HubRuntime.automationLastError = "Open Teslink to resume monitoring" }
        }
        DriveEvents.changed(context)
    }
    const val AUTOMATIC = "com.teslahub.app.AUTOMATIC_START"
    const val STOP_LOCAL_ROUTE = "com.teslahub.app.STOP_LOCAL_ROUTE"

    // Main-thread desired ownership also covers the interval before Android delivers
    // onStartCommand. A late automatic delivery must never undo a manual stop.
    enum class Owner {
        MANUAL, AUTOMATIC;

        companion object {
            fun onStart(current: Owner?, automatic: Boolean) =
                if (automatic) current ?: AUTOMATIC else MANUAL
            fun mayStop(current: Owner?, automaticOnly: Boolean) =
                !automaticOnly || current == AUTOMATIC
        }
    }
    internal enum class TeslaModeAction(val label: String) {
        START("Start projection"),
        STOP("Stop projection"),
        STOPPING("Stopping…");

        companion object {
            fun resolve(projectionActive: Boolean, projectionStopping: Boolean,
                        launcherRequested: Boolean, launcherRunning: Boolean) = when {
                projectionStopping -> STOPPING
                projectionActive || launcherRequested || launcherRunning -> STOP
                else -> START
            }
        }
    }

    var launcherOwner: Owner? = null
        private set
    var routeProblem: String? = null
        private set

    fun startLauncher(context: Context, automatic: Boolean): String? {
        val prefs = HubPreferences(context)
        if (automatic && (!prefs.automationEnabled || !prefs.autoTeslaAndroidAutoEnabled ||
                !HubRuntime.carConnected || prefs.suppressed(DriveActionGate.Action.TESLA))) return null
        launcherOwner = Owner.onStart(launcherOwner, automatic)
        val action = if (launcherOwner == Owner.AUTOMATIC) AUTOMATIC else null
        try {
            context.startForegroundService(Intent(context, HubService::class.java).setAction(action))
        } catch (e: RuntimeException) {
            if (!HubRuntime.serviceRunning && !HubRuntime.localRouteRunning) launcherOwner = null
            return "Browser server start blocked (${e.javaClass.simpleName}). Open Teslink and retry."
        }
        routeProblem = try {
            when {
                HubRuntime.localRouteRunning -> null
                NetworkDiagnostics.read(context).vpnActive -> "Another VPN is active. Disconnect it to use the Tesla address."
                VpnService.prepare(context) != null -> "Approve the local browser route on the phone."
                else -> {
                    context.startForegroundService(Intent(context, LocalRouteService::class.java).setAction(action))
                    null
                }
            }
        } catch (e: RuntimeException) { "Local route unavailable (${e.javaClass.simpleName})" }
        DriveEvents.changed(context)
        return routeProblem
    }

    fun startTeslaMode(context: Context, automatic: Boolean): String? {
        val routeIssue = startLauncher(context, automatic)
        if (launcherOwner == null) return routeIssue
        return AndroidAutoController.startTeslaReceiver(context, automatic) ?: routeIssue
    }

    internal fun teslaModeAction() = TeslaModeAction.resolve(
        AndroidAutoController.teslaActive(), TeslaReceiverClient.isStopping,
        launcherOwner != null, HubRuntime.serviceRunning || HubRuntime.localRouteRunning
    )

    fun stopTeslaMode(context: Context, automaticOnly: Boolean = false) {
        AndroidAutoController.stopTeslaReceiver(context, automaticOnly)
        stopLauncher(context, automaticOnly)
    }

    fun stopLauncher(context: Context, automaticOnly: Boolean = false) {
        if (!Owner.mayStop(launcherOwner, automaticOnly)) return
        launcherOwner = null
        ProjectionVideo.forgetBrowser()
        routeProblem = null
        if (HubRuntime.localRouteRunning) stopLocalRoute(context)
        context.stopService(Intent(context, HubService::class.java))
        DriveEvents.changed(context)
    }

    fun stopAutomatic(context: Context) {
        HotspotController.cancelAutomaticStart()
        HotspotController.stopAutomatic(context)
        stopTeslaMode(context, automaticOnly = true)
    }

    fun stopLocalRoute(context: Context) {
        // Android binds to an established VpnService. stopService alone leaves it bound,
        // so the service must close its tunnel before Android can destroy it.
        try {
            context.startService(Intent(context, LocalRouteService::class.java).setAction(STOP_LOCAL_ROUTE))
        } catch (e: Exception) {
            HubRuntime.automationLastError = "Local connection stop blocked: ${e.javaClass.simpleName}; open Teslink and stop it"
        }
    }

    fun disableAutomation(context: Context) {
        HubPreferences(context).automationEnabled = false
        context.stopService(Intent(context, AutomationService::class.java))
        stopAutomatic(context)
        HubRuntime.automationStatus = "Disabled"
    }

    const val CONNECTED_EVENT = "selected_car_connected_event"

    fun resumeMonitoring(context: Context, connectedEvent: Boolean = false): String? = try {
        context.startForegroundService(Intent(context, AutomationService::class.java).putExtra(CONNECTED_EVENT, connectedEvent))
        null
    } catch (e: Exception) {
        "Connection monitor could not start: ${e.javaClass.simpleName}; open Teslink to resume".also {
            HubRuntime.automationLastError = it
            HubRuntime.automationStatus = "Needs attention"
        }
    }
}
