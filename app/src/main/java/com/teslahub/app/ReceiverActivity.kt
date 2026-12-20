package com.teslahub.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

class ReceiverActivity : Activity() {
    private lateinit var details: TextView
    private lateinit var serverToggle: android.widget.Switch
    private lateinit var recoveryStatus: TextView
    private lateinit var recoveryButton: android.widget.Button
    private var updating = false
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            if (::details.isInitialized) {
                details.text = report().toString(2)
                renderRecovery()
                updating = true; serverToggle.isChecked = HubPreferences(this@ReceiverActivity).manageHeadunitServer; updating = false
                val state = AndroidAutoController.stateJson()
                serverToggle.isEnabled = !state.optBoolean("connected") && !state.optBoolean("starting") && !HotspotController.busy
            }
            handler.postDelayed(this, 5000)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        DriveUi.installTheme(this)
        super.onCreate(savedInstanceState)
        val p = DriveUi.colors(this)
        val diagnostics = intent.getBooleanExtra("diagnostics_tab", false)
        val root = PremiumUi.page(this)
        PremiumUi.title(this, root, if (diagnostics) "Diagnostics" else "Android Auto setup", if (diagnostics) null else { { finish() } })
        val shell = PremiumUi.shell(this) { tab ->
            if (!diagnostics || tab != PremiumUi.Tab.DIAGNOSTICS) PremiumUi.goToMain(this, tab)
        }
        val assistance = DriveUi.card(this, root)
        assistance.addView(DriveUi.text(this, "Drive assistance", 20f, bold = true))
        assistance.addView(DriveUi.text(this, "Android can disable or disconnect Accessibility access independently of your Teslink preferences. Restore it here if either managed action is blocked. Manual Android Auto and phone hotspot settings remain available.", 14f, p.muted))
        DriveUi.gap(this, assistance, 12)
        assistance.addView(DriveUi.button(this, "Restore Drive assistance") { DriveAssistance.repair(this) }, LinearLayout.LayoutParams(-1, -2))
        val recovery = DriveUi.card(this, root)
        recovery.addView(DriveUi.text(this, "Recover after force-stop", 20f, bold = true))
        recovery.addView(DriveUi.text(this, "Optional USB setup lets Teslink restore its own previously approved Drive assistance when you reopen it after a force-stop. Recovery stays off until you enable it. Android's live service connection still determines readiness.", 14f, p.muted))
        DriveUi.gap(this, recovery, 12)
        recoveryStatus = DriveUi.text(this, "", 14f, p.muted); recovery.addView(recoveryStatus)
        recoveryButton = DriveUi.button(this, "Enable recovery") { ForceStopRecovery.configure(this) { renderRecovery() } }
        recovery.addView(recoveryButton, LinearLayout.LayoutParams(-1, -2))
        DriveUi.gap(this, recovery, 8)
        recovery.addView(DriveUi.button(this, "USB permission setup & removal") { ForceStopRecovery.usbSetup(this) }, LinearLayout.LayoutParams(-1, -2))
        renderRecovery()
        val aa = DriveUi.card(this, root)
        aa.addView(DriveUi.text(this, "Android Auto", 20f, bold = true))
        aa.addView(DriveUi.text(this, "1. Read the receiver notice.\n2. Enable server assistance below, or start the server manually in Android Auto settings.\n3. In Teslink, start Phone Mode or Tesla projection. Tesla projection uses the separate Teslink Receiver APK. Start the developer headunit server before locking the phone.", 15f, p.muted))
        DriveUi.gap(this, aa, 16)
        aa.addView(DriveUi.button(this, "Read receiver notice") { AndroidAutoController.openReceiverSetup(this) }, LinearLayout.LayoutParams(-1, -2))
        DriveUi.gap(this, aa, 8)
        aa.addView(DriveUi.button(this, "Android Auto settings") { AndroidAutoController.openAndroidAutoSettings(this) }, LinearLayout.LayoutParams(-1, -2))
        DriveUi.gap(this, aa, 12)
        aa.addView(DriveUi.text(this, "Android Auto 17.4 and newer requires the headunit server throughout this same-phone session. Optional assistance starts it before the receiver and stops it after the receiver closes. Developer mode must be enabled once in Android Auto. The phone must be unlocked for settings actions.", 13f, p.muted))
        DriveUi.gap(this, aa, 16)
        val serverRow = DriveUi.row(this)
        serverRow.addView(DriveUi.text(this, "Manage headunit server", 16f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        serverToggle = DriveUi.toggle(this, "Manage Android Auto headunit server for the session", HubPreferences(this).manageHeadunitServer) { checked ->
            if (!updating) {
                if (checked) HeadunitServerController.setup(this) { updating = true; serverToggle.isChecked = true; updating = false }
                else HubPreferences(this).manageHeadunitServer = false
                updating = true; serverToggle.isChecked = HubPreferences(this).manageHeadunitServer; updating = false
                DriveEvents.changed(this)
            }
        }
        serverRow.addView(serverToggle); aa.addView(serverRow)
        aa.addView(DriveUi.text(this, "Stop Android Auto before changing this option. A server you started manually will be left on. When the phone is locked, cleanup waits until you unlock it.", 13f, p.muted))
        DriveUi.gap(this, aa, 8)
        aa.addView(DriveUi.button(this, "Set up server assistance") { HeadunitServerController.setup(this) }, LinearLayout.LayoutParams(-1, -2))
        DriveUi.gap(this, aa, 8)
        aa.addView(DriveUi.button(this, "Manual server options") { DriveAssistance.manualServer(this) }, LinearLayout.LayoutParams(-1, -2))
        val audio = DriveUi.card(this, root)
        audio.addView(DriveUi.text(this, "Tesla Bluetooth audio", 20f, bold = true))
        audio.addView(DriveUi.text(this, "Pair the phone with the Tesla and enable Media audio and Phone calls for that pairing. Choose Bluetooth as the audio source in the Tesla. Tesla Mode leaves audio and microphone routing to Android.", 14f, p.muted))
        audio.addView(DriveUi.button(this, "Bluetooth settings") {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }, LinearLayout.LayoutParams(-1, -2))
        val battery = DriveUi.card(this, root)
        battery.addView(DriveUi.text(this, "Battery & background", 20f, bold = true))
        battery.addView(DriveUi.text(this, "Teslink's connection monitor waits for Bluetooth events without holding a wake lock in standby. On ColorOS or HyperOS, allow background activity for Teslink and Teslink Receiver; on HyperOS, consider No restrictions if background operation is interrupted. Internet sharing, navigation and active projection affect battery use.", 14f, p.muted))
        DriveUi.gap(this, battery, 12)
        battery.addView(DriveUi.button(this, "App battery & permissions") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }, LinearLayout.LayoutParams(-1, -2))
        if (TeslaReceiverClient.compatibleReceiver(this)) {
            battery.addView(DriveUi.button(this, "Receiver battery & permissions") {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ReceiverBridge.RECEIVER}")))
            }, LinearLayout.LayoutParams(-1, -2))
        }
        val debug = DriveUi.card(this, root)
        debug.addView(DriveUi.text(this, "Diagnostics", 20f, bold = true))
        debug.addView(DriveUi.text(this, "This report excludes account data, location, video and Bluetooth addresses.", 13f, p.muted))
        DriveUi.gap(this, debug, 12)
        debug.addView(DriveUi.button(this, "Copy diagnostics") {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Teslink diagnostics", report().toString(2)))
        }, LinearLayout.LayoutParams(-1, -2))
        details = DriveUi.text(this, "", 12f, p.muted); debug.addView(details)
        val source = DriveUi.card(this, root)
        source.addView(DriveUi.text(this, "Open source", 20f, bold = true))
        source.addView(DriveUi.text(this, "Teslink includes a modified Open Headunit receiver. The combined source follows AGPL-3.0-or-later. Source, pinned receiver revision, patches and notices are available in the project.", 13f, p.muted))
        DriveUi.gap(this, source, 12)
        source.addView(DriveUi.button(this, "Read AGPL license") {
            val content = assets.open("notices/AGPL-3.0.txt").bufferedReader().use { it.readText() } + "\n\n" +
                assets.open("notices/COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt").bufferedReader().use { it.readText() }
            val text = DriveUi.text(this, content, 13f).apply { setPadding(24, 24, 24, 24) }
            AlertDialog.Builder(this).setTitle("AGPL-3.0-or-later").setView(android.widget.ScrollView(this).apply { addView(text) })
                .setPositiveButton("Close", null).show()
        }, LinearLayout.LayoutParams(-1, -2))
        DriveUi.gap(this, source, 8)
        source.addView(DriveUi.button(this, "Source & licenses") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/pedro26santos/Teslink")))
        }, LinearLayout.LayoutParams(-1, -2))
        source.addView(DriveUi.text(this, "Teslink ${AppInfo.version(this)}", 12f, p.muted))
        shell.show(root, if (diagnostics) PremiumUi.Tab.DIAGNOSTICS else PremiumUi.Tab.SETTINGS)
    }
    private fun report(): JSONObject {
        val prefs = HubPreferences(this)
        return JSONObject().put("appVersion", AppInfo.version(this)).put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            .put("android", Build.VERSION.RELEASE).put("automatic", prefs.automationEnabled)
            .put("autoTeslaAndroidAutoEnabled", prefs.autoTeslaAndroidAutoEnabled).put("autoHotspotEnabled", prefs.autoHotspotEnabled)
            .put("companionApproved", PhoneAutoLaunch.associated(this)).put("carConnected", HubRuntime.carConnected)
            .put("monitorRunning", HubRuntime.automationMonitorRunning).put("idlePolling", false)
            .put("waitingForUnlock", HubRuntime.waitingForUnlock).put("phoneUnlock", PhoneUnlockMonitor.snapshot(this))
            .put("disconnectSeconds", prefs.graceSeconds).put("hotspot", HotspotAssistance.state(this).label).put("hotspotAction", HubRuntime.hotspotDetail)
            .put("hotspotAssistanceEnabled", HotspotController.available(this)).put("automaticHotspotOwned", prefs.automaticHotspotOwned)
            .put("hotspotServiceConnected", HotspotController.service != null)
            .put("driveAssistance", DriveAssistance.snapshot(this))
            .put("forceStopRecovery", ForceStopRecovery.snapshot(this))
            .put("headunitServer", HeadunitServerController.snapshot(this))
            .put("lastError", HubRuntime.automationLastError ?: JSONObject.NULL)
            .put("localRoute", HubRuntime.localRouteStatus).put("browserConnected", HubRuntime.browserConnected())
            .put("teslaReceiver", TeslaReceiverClient.diagnostics())
            .put("recentBrowserProjection", BrowserProjectionEvidence.snapshot(this))
            .put("browserServer", HubRuntime.serverError).put("receiver", AndroidAutoController.stateJson())
    }
    override fun onStart() { super.onStart(); handler.post(refresh) }
    private fun renderRecovery() {
        recoveryStatus.text = ForceStopRecovery.status(this)
        recoveryButton.text = if (ForceStopRecovery.enabled(this)) "Disable recovery" else "Enable recovery"
    }
    override fun onStop() { handler.removeCallbacksAndMessages(null); super.onStop() }
}
