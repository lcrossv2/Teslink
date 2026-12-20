package com.teslahub.app

import android.app.*
import android.content.*
import android.os.*
import androidx.core.content.ContextCompat

/** One event-driven Tesla monitor. There is no recurring idle timer, scan or wake lock. */
class AutomationService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var monitor: TeslaBluetoothMonitor? = null
    private var address: String? = null
    private var observation = ConnectionSession.Observation.UNKNOWN
    private var session = ConnectionSession()
    private val actions = DriveActionGate()
    private var hotspotStopRequested = false
    private var notificationText = ""
    private var assistanceObserver: AutoCloseable? = null
    private var hotspotObserver: AutoCloseable? = null
    private var unlockObserver: AutoCloseable? = null
    private var assistanceReady = false
    private val deadline = Runnable { evaluate() }
    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != DriveEvents.ENGINE) return
            if (intent.getBooleanExtra(DriveEvents.TESLA_LOCKED_SETUP, false) && HubRuntime.carConnected) {
                val prefs = HubPreferences(this@AutomationService)
                if (prefs.autoTeslaAndroidAutoEnabled && prefs.manageHeadunitServer &&
                    !prefs.suppressed(DriveActionGate.Action.TESLA) && HeadunitServerController.available(this@AutomationService)) {
                    actions.retryAfterSetupFailure(DriveActionGate.Action.TESLA, PhoneUnlockMonitor.locked(this@AutomationService))
                }
            }
            evaluate()
        }
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("teslahub_connection", "Tesla connection", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        ContextCompat.registerReceiver(this, events, IntentFilter(DriveEvents.ENGINE), ContextCompat.RECEIVER_NOT_EXPORTED)
        hotspotObserver = HotspotAssistance.observe(this) {
            // An external off/on cycle is a different hotspot from the one Teslink started.
            val prefs = HubPreferences(this)
            if (prefs.automaticHotspotOwned && HotspotAssistance.state(this) == HotspotAssistance.State.OFF) {
                prefs.automaticHotspotOwned = false
            }
            DriveEvents.changed(this)
        }
        unlockObserver = PhoneUnlockMonitor.observe(this) {
            val wasWaiting = actions.awaitingUnlock
            actions.unlocked(); hotspotStopRequested = false
            if (wasWaiting) HubRuntime.automationLastError = null
            monitor?.refresh()
            evaluate()
        }
        assistanceReady = DriveAssistance.state(this) == DriveAssistanceState.READY
        assistanceObserver = DriveAssistance.observe(this) {
            val ready = DriveAssistance.state(this) == DriveAssistanceState.READY
            if (ready && !assistanceReady) { actions.reset(); hotspotStopRequested = false }
            assistanceReady = ready
            evaluate()
        }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(3, notification("Waiting for Tesla"))
        val prefs = HubPreferences(this).apply { publish() }
        if (!prefs.automationEnabled || prefs.carAddress == null || !TeslaBluetoothMonitor.hasPermission(this) ||
            !prefs.autoTeslaAndroidAutoEnabled && !prefs.autoHotspotEnabled) {
            stopSelf(); return START_NOT_STICKY
        }
        if (monitor == null || address != prefs.carAddress) {
            if (address != null) NetworkControl.stopAutomatic(this)
            monitor?.close(); session = prefs.restoreConnection(); actions.reset()
            address = prefs.carAddress; observation = ConnectionSession.Observation.UNKNOWN
            HubRuntime.automationMonitorRunning = true; HubRuntime.automationLastError = null
            monitor = TeslaBluetoothMonitor(this, address!!) { value, detail ->
                observation = value; HubRuntime.bluetoothStatus = detail; evaluate()
            }
            try { monitor!!.start() }
            catch (e: Exception) { HubRuntime.automationLastError = "Bluetooth monitoring unavailable: ${e.javaClass.simpleName}"; stopSelf(); return START_NOT_STICKY }
        }
        if (intent?.action == NetworkControl.SETTINGS_CHANGED) { actions.reset(); hotspotStopRequested = false }
        if (intent?.getBooleanExtra(NetworkControl.CONNECTED_EVENT, false) == true) monitor?.connectedEvent()
        else monitor?.refresh()
        evaluate(); return START_STICKY
    }
    private fun evaluate() {
        if (!HubRuntime.automationMonitorRunning) return
        val prefs = HubPreferences(this)
        if (!prefs.automationEnabled || !prefs.autoTeslaAndroidAutoEnabled && !prefs.autoHotspotEnabled) { stopSelf(); return }
        val now = SystemClock.elapsedRealtime()
        val previousActive = session.active
        val previousDisconnect = session.disconnectedAt
        val effect = session.update(observation, now, prefs.graceSeconds * 1000L)
        if (previousActive != session.active || previousDisconnect != session.disconnectedAt) prefs.saveConnection(session)
        HubRuntime.carConnected = observation == ConnectionSession.Observation.CONNECTED
        if (effect == ConnectionSession.Effect.START) { actions.reset(); hotspotStopRequested = false; HubRuntime.automationLastError = null }
        if (observation == ConnectionSession.Observation.DISCONNECTED && session.remainingSeconds(now, prefs.graceSeconds * 1000L) == null)
            prefs.clearManualStops()
        if (effect == ConnectionSession.Effect.STOP) {
            if (prefs.stopOnDisconnect) {
                hotspotStopRequested = false
                NetworkControl.stopAutomatic(this)
            }
            actions.reset()
        }
        if (!HubRuntime.carConnected) actions.disconnected()
        if (!prefs.autoTeslaAndroidAutoEnabled) {
            NetworkControl.stopTeslaMode(this, automaticOnly = true)
        }
        if (!HubRuntime.carConnected || !prefs.autoHotspotEnabled) HotspotController.cancelAutomaticStart()
        val stopHotspot = !prefs.autoHotspotEnabled || prefs.stopOnDisconnect &&
            observation == ConnectionSession.Observation.DISCONNECTED && session.remainingSeconds(now, prefs.graceSeconds * 1000L) == null
        if (stopHotspot && prefs.automaticHotspotOwned && !hotspotStopRequested && !HotspotController.busy) {
            hotspotStopRequested = true; HotspotController.stopAutomatic(this)
        }
        if (HubRuntime.carConnected) {
            if (actions.claim(DriveActionGate.Action.HOTSPOT, prefs.autoHotspotEnabled,
                    PhoneUnlockMonitor.locked(this), HotspotController.busy, prefs.suppressed(DriveActionGate.Action.HOTSPOT))) {
                HotspotController.request(this, true, true) { problem ->
                    if (problem != null && PhoneUnlockMonitor.locked(this)) actions.deferUntilUnlock(DriveActionGate.Action.HOTSPOT)
                }
            }
            if (actions.claim(DriveActionGate.Action.TESLA,
                    prefs.autoTeslaAndroidAutoEnabled, locked = false,
                    busy = HotspotController.busy, suppressed = prefs.suppressed(DriveActionGate.Action.TESLA))) {
                HubRuntime.automationLastError = NetworkControl.startTeslaMode(this, automatic = true)
            }
        }
        HubRuntime.waitingForUnlock = HubRuntime.carConnected && actions.awaitingUnlock
        val remaining = session.remainingSeconds(now, prefs.graceSeconds * 1000L)
        HubRuntime.shutdownRemainingSeconds = remaining
        HubRuntime.shutdownAtElapsedMillis = remaining?.let { now + it * 1000L }
        handler.removeCallbacks(deadline)
        if (remaining != null) handler.postDelayed(deadline, remaining.coerceAtLeast(1) * 1000L)
        HubRuntime.automationStatus = when {
            remaining != null -> "Disconnect delay"
            HubRuntime.waitingForUnlock -> "Tesla connected · waiting for unlock"
            HubRuntime.carConnected -> "Tesla connected"
            observation == ConnectionSession.Observation.UNKNOWN -> "Checking Bluetooth"
            else -> "Waiting for Tesla"
        }
        val text = if (HubRuntime.waitingForUnlock) "Unlock your phone; enabled actions will continue while Tesla is connected"
        else if (DriveAssistance.needed(this)) DriveAssistance.neededDetail(this).orEmpty() else HubRuntime.automationLastError ?: when {
            remaining != null && prefs.stopOnDisconnect -> "Tesla disconnected; automatic actions end in ${remaining}s"
            HubRuntime.carConnected -> if (prefs.autoTeslaAndroidAutoEnabled && NetworkControl.launcherOwner != null) AndroidAutoController.teslaLabel() else HotspotController.label(this)
            else -> "Waiting for your Tesla · no scanning or idle polling"
        }
        if (text != notificationText) {
            notificationText = text; getSystemService(NotificationManager::class.java).notify(3, notification(text))
        }
        DriveEvents.changed(this)
    }
    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 31, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val hotspot = PendingIntent.getActivity(this, 32, HotspotAssistance.settingsIntent(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = Notification.Builder(this, "teslahub_connection").setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Teslink").setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
        if (DriveAssistance.needed(this)) {
            val repair = PendingIntent.getActivity(this, 33, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(DriveAssistance.REPAIR, true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            builder.addAction(Notification.Action.Builder(null, "Restore assistance", repair).build())
        }
        if (HubRuntime.carConnected && HubPreferences(this).autoHotspotEnabled)
            builder.addAction(Notification.Action.Builder(null, "Hotspot", hotspot).build())
        return builder.build()
    }
    override fun onDestroy() {
        hotspotObserver?.close(); hotspotObserver = null
        assistanceObserver?.close(); assistanceObserver = null
        unlockObserver?.close(); unlockObserver = null
        handler.removeCallbacksAndMessages(null); monitor?.close(); unregisterReceiver(events)
        HubRuntime.automationMonitorRunning = false; HubRuntime.carConnected = false
        HubRuntime.waitingForUnlock = false
        HubRuntime.shutdownRemainingSeconds = null; HubRuntime.shutdownAtElapsedMillis = null
        HubRuntime.automationStatus = if (HubPreferences(this).automationEnabled) "Monitoring paused" else "Disabled"
        val prefs = HubPreferences(this)
        HotspotController.cancelAutomaticStart()
        if (!prefs.automationEnabled || !prefs.autoTeslaAndroidAutoEnabled && !prefs.autoHotspotEnabled) NetworkControl.stopAutomatic(this)
        DriveEvents.changed(this); super.onDestroy()
    }
}
