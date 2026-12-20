package com.teslahub.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject

/** Same-process engine contract. The single APK installs its real receiver implementation. */
object AndroidAutoController {
    interface Engine {
        fun snapshot(): JSONObject
        fun start(context: Context, requestId: Long)
        fun stop(automaticOnly: Boolean)
        fun setup(activity: Activity)
    }
    private var engine: Engine? = null
    private var app: Context? = null
    private var command = "Ready"
    private var error: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private var generation = 0L
    private var starting = false
    private var teslaPreparation = 0L
    private var preparingTesla = false
    private var preparingTeslaAutomatically = false
    private var unlockObserver: AutoCloseable? = null
    private var pendingServerStop = false
    private var stopAttempted = false
    private var stopDeadline = 0L
    private val stopCheck = Runnable { checkServerCleanup() }

    fun install(context: Context, value: Engine) {
        app = context.applicationContext; engine = value
        unlockObserver?.close()
        unlockObserver = PhoneUnlockMonitor.observe(context) {
            retryServerCleanup(context.applicationContext)
        }
    }

    fun stateJson(): JSONObject {
        val session = try { engine?.snapshot() ?: JSONObject() } catch (_: Exception) { JSONObject() }
        val connected = session.optBoolean("connected")
        val video = ReceiverSessionEvidence.videoDecoded(connected, session.optBoolean("transportStarted"), session.optLong("framesRendered"))
        val label = when {
            engine == null -> "Receiver not in this APK; use the single-app build"
            video -> "Android Auto running"
            starting -> command
            connected -> "Connecting Android Auto"
            error != null -> error!!
            else -> "Ready to start"
        }
        return JSONObject().put("label", label).put("receiverInstalled", engine != null)
            .put("receiverVersion", app?.let(AppInfo::version) ?: "Unknown")
            .put("androidAutoVersion", session.optString("androidAutoVersion", "Unknown"))
            .put("connected", connected).put("starting", starting).put("fresh", engine != null).put("videoDecodedOnPhone", video)
            .put("startedAutomatically", connected && session.optBoolean("startedAutomatically"))
            .put("headunitServerRequired", session.optBoolean("headunitServerRequired", true))
            .put("command", command).put("error", error ?: JSONObject.NULL).put("session", session)
            .put("headunit", app?.let(HeadunitServerController::snapshot) ?: JSONObject())
    }
    fun teslaActive() = preparingTesla || TeslaReceiverClient.active
    // Both HTTP listeners run off the main thread. Serialize browser launches with phone and Bluetooth actions.
    fun openFromBrowser(context: Context): String? {
        val request = java.util.concurrent.FutureTask<String?> {
            if (NetworkControl.launcherOwner == null) "Start Tesla projection on the phone."
            else startTeslaReceiver(context, automatic = NetworkControl.launcherOwner == NetworkControl.Owner.AUTOMATIC)
        }
        handler.post(request)
        return try { request.get(4, java.util.concurrent.TimeUnit.SECONDS) }
        catch (_: Exception) { request.cancel(false); "The phone is busy. Open Android Auto again." }
    }
    fun teslaLabel() = if (preparingTesla) "Preparing Android Auto's headunit server" else TeslaReceiverClient.label

    fun startTeslaReceiver(context: Context, automatic: Boolean): String? {
        if (phoneActive()) return TeslaReceiverClient.problem(context, "Stop Phone Mode before starting Tesla projection")
        if (teslaActive()) return null
        if (!stateJson().getJSONObject("session").optBoolean("setupAccepted"))
            return TeslaReceiverClient.problem(context, "Read the receiver notice in Android Auto setup")
        if (!TeslaReceiverClient.compatibleReceiver(context))
            return TeslaReceiverClient.problem(context, "Install the Teslink Receiver APK signed with the same key")
        val prefs = HubPreferences(context)
        if (PhoneUnlockMonitor.locked(context) || !prefs.manageHeadunitServer ||
            !HeadunitServerController.available(context) || HotspotController.busy) {
            return TeslaReceiverClient.start(context, automatic)
        }
        val preparation = ++teslaPreparation
        preparingTesla = true
        preparingTeslaAutomatically = automatic
        DriveEvents.changed(context)
        HeadunitServerController.start(context, automatic) {
            if (preparation == teslaPreparation) {
                preparingTesla = false
                if (automatic && (!prefs.automationEnabled || !prefs.autoTeslaAndroidAutoEnabled ||
                        !HubRuntime.carConnected || prefs.suppressed(DriveActionGate.Action.TESLA))) {
                    requestServerCleanup(context)
                    DriveEvents.changed(context)
                    return@start
                }
                // Even if Settings could not confirm it, a manually running server may answer.
                if (TeslaReceiverClient.start(context, automatic) != null) requestServerCleanup(context)
            } else requestServerCleanup(context)
            DriveEvents.changed(context)
        }
        return null
    }

    fun stopTeslaReceiver(context: Context, automaticOnly: Boolean = false) {
        if (preparingTesla && (!automaticOnly || preparingTeslaAutomatically)) {
            teslaPreparation++
            preparingTesla = false
            HotspotController.service?.cancelHeadunitStart()
            requestServerCleanup(context)
        }
        TeslaReceiverClient.stop(automaticOnly)
    }

    fun acceptsPhoneStart(requestId: Long) = starting && requestId == generation
    fun phoneActive() = stateJson().let { it.optBoolean("connected") || it.optBoolean("starting") ||
        it.optJSONObject("session")?.optBoolean("serviceRunning") == true }
    fun label() = stateJson().getString("label")

    fun startPhoneReceiver(activity: Activity, prepareServer: Boolean = true) {
        if (teslaActive()) {
            error = "Stop Tesla projection before starting Phone Mode"
            DriveEvents.changed(activity)
            return
        }
        if (prepareServer && HubPreferences(activity).manageHeadunitServer && !HeadunitServerController.available(activity)) {
            DriveAssistance.manualStartOptions(activity); return
        }
        error = beginStart(activity, prepareServer)
        DriveEvents.changed(activity)
    }
    private fun beginStart(context: Context, prepareServer: Boolean): String? {
        if (starting || stateJson().optBoolean("connected")) return null
        val snapshot = stateJson().optJSONObject("session") ?: JSONObject()
        if (engine == null) return "Install the single-app Teslink APK"
        if (!snapshot.optBoolean("setupAccepted")) return "Read and accept the receiver notice in Android Auto setup"
        if (HotspotController.busy) return "Settings assistance is busy; try again"
        if (snapshot.optBoolean("serviceRunning")) return "Android Auto is still closing; try again in a moment"
        val owner = ++generation
        error = null; starting = true
        pendingServerStop = false; stopAttempted = false; handler.removeCallbacks(stopCheck)
        command = if (prepareServer && HubPreferences(context).manageHeadunitServer) "Preparing Android Auto's server…" else "Starting Android Auto…"
        DriveEvents.changed(context)
        val prepared: (String?) -> Unit = { problem ->
            if (owner != generation) {
                requestServerCleanup(context)
            } else if (problem != null) {
                starting = false; error = problem
                requestServerCleanup(context)
            } else try {
                engine!!.start(context, owner)
                command = "Starting Android Auto…"
                confirmStartup(context.applicationContext, owner)
            } catch (e: Exception) {
                starting = false; error = e.message?.take(160) ?: "Android Auto opening blocked"
                requestServerCleanup(context)
            }
            DriveEvents.changed(context)
        }
        if (prepareServer) HeadunitServerController.start(context, false, prepared) else prepared(null)
        return error
    }
    private fun confirmStartup(context: Context, owner: Long) {
        handler.postDelayed({
            if (owner != generation) return@postDelayed
            starting = false
            if (!stateJson().optBoolean("videoDecodedOnPhone")) {
                try { engine?.stop(false) } catch (_: Exception) { }
                error = "Android Auto needs setup; check its headunit server"
                requestServerCleanup(context)
                DriveEvents.engineChanged(context); DriveEvents.changed(context)
            }
            DriveEvents.changed(context)
        }, 30_000)
    }
    fun stopPhoneReceiver(context: Context) {
        generation++; starting = false; error = null
        HotspotController.service?.cancelHeadunitStart()
        try { engine?.stop(false); command = "Stopped" }
        catch (e: Exception) { error = "Could not stop Android Auto: ${e.javaClass.simpleName}" }
        requestServerCleanup(context); DriveEvents.changed(context)
    }
    fun receiverChanged(context: Context) {
        handler.post {
            val state = stateJson()
            if (state.optBoolean("connected")) starting = false
            if (!starting && HubPreferences(context).headunitServerOwned &&
                !state.optBoolean("connected") && !state.getJSONObject("session").optBoolean("serviceRunning")) pendingServerStop = true
            checkServerCleanup()
        }
    }
    fun retryServerCleanup(context: Context) {
        handler.post { stopAttempted = false; receiverChanged(context) }
    }
    private fun requestServerCleanup(context: Context) {
        if (!HubPreferences(context).headunitServerOwned) return
        pendingServerStop = true; stopAttempted = false
        stopDeadline = SystemClock.elapsedRealtime() + 10_000
        checkServerCleanup()
    }
    private fun checkServerCleanup() {
        val context = app ?: return
        handler.removeCallbacks(stopCheck)
        if (!pendingServerStop || starting || stopAttempted || teslaActive()) return
        val state = stateJson()
        if (!HeadunitSessionPolicy.serverCanStop(starting, state.optBoolean("connected"), state.getJSONObject("session").optBoolean("serviceRunning"))) {
            if (SystemClock.elapsedRealtime() < stopDeadline) handler.postDelayed(stopCheck, 250)
            return // Final receiver-destroy event also checks cleanup, without an idle timer.
        }
        if (HotspotController.busy) return // The finishing Settings task emits an engine event.
        stopAttempted = true
        HeadunitServerController.stopOwned(context) { problem ->
            if (problem == null) { pendingServerStop = false; stopAttempted = false }
            DriveEvents.changed(context)
        }
    }
    fun openReceiverSetup(activity: Activity) { engine?.setup(activity) }
    fun openAndroidAutoSettings(activity: Activity) {
        try { activity.startActivity(Intent(Intent.ACTION_APPLICATION_PREFERENCES).setPackage("com.google.android.projection.gearhead")) }
        catch (_: Exception) { error = "Android Auto settings unavailable" }
    }
}
