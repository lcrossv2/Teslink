package com.teslahub.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast

class ConnectionSettingsActivity : Activity() {
    private lateinit var prefs: HubPreferences
    private var pendingEnable = false
    override fun onCreate(savedInstanceState: Bundle?) {
        DriveUi.installTheme(this)
        super.onCreate(savedInstanceState); prefs = HubPreferences(this)
        pendingEnable = savedInstanceState?.getBoolean("pendingEnable") ?: intent.getBooleanExtra("enable_monitor", false)
        build()
        if (pendingEnable) prepareAutomation()
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putBoolean("pendingEnable", pendingEnable); super.onSaveInstanceState(outState) }
    override fun onResume() { super.onResume(); if (::prefs.isInitialized) build() }
    private fun build() {
        val p = DriveUi.colors(this)
        val section = intent.getStringExtra("section").orEmpty()
        val title = when (section) {
            "connection" -> "Bluetooth & Connection"
            "appearance" -> "Vehicle & Appearance"
            "phone" -> "Android Auto · Phone"
            "tesla" -> "Android Auto · Tesla"
            else -> "Settings"
        }
        val root = PremiumUi.page(this)
        PremiumUi.title(this, root, title) { finish() }
        val shell = PremiumUi.shell(this) { PremiumUi.goToMain(this, it) }
        val connection = DriveUi.card(this, root)
        connection.addView(DriveUi.text(this, "Bluetooth & Connection", 18f, bold = true))
        DriveUi.setting(this, connection, "Your Tesla", if (prefs.carAddress == null) "Choose phone/audio Bluetooth" else prefs.carName) { selectDevice() }
        DriveUi.setting(this, connection, "Companion device approval", if (PhoneAutoLaunch.associated(this)) "Allowed for your Tesla" else "One-time companion approval") {
            PhoneAutoLaunch.request(this) { message(it); build() }
        }
        DriveUi.switchRow(this, connection, "Connect automatically", "Run enabled actions when this Tesla connects", prefs.automationEnabled) { checked ->
            if (checked) prepareAutomation() else { NetworkControl.disableAutomation(this); build() }
        }
        DriveUi.switchRow(this, connection, "Stop after disconnect", "End actions started automatically; leave manual sessions alone", prefs.stopOnDisconnect) {
            prefs.stopOnDisconnect = it; NetworkControl.settingsChanged(this)
        }
        DriveUi.setting(this, connection, "Disconnect delay", "${prefs.graceSeconds} seconds · reconnect cancels shutdown") {
            val delays = intArrayOf(10, 30, 60, 120, 300)
            DriveUi.choose(this, "Disconnect delay", delays.map { "$it seconds" }.toTypedArray(), delays.indexOf(prefs.graceSeconds)) {
                prefs.graceSeconds = delays[it]; NetworkControl.settingsChanged(this); build()
            }
        }
        DriveUi.switchRow(this, connection, "Resume after phone restart", "Restore the saved monitor after you unlock the phone", prefs.resumeAfterBoot) { prefs.resumeAfterBoot = it }
        val display = DriveUi.card(this, root)
        display.addView(DriveUi.text(this, "Display preferences", 18f, bold = true))
        DriveUi.setting(this, display, "Resolution", if (prefs.resolution == 720) "720p · recommended for lower power use" else "1080p · more detail, more processing") {
            DriveUi.choose(this, "Resolution", arrayOf("720p — efficient", "1080p — sharper"), if (prefs.resolution == 720) 0 else 1) {
                prefs.resolution = if (it == 0) 720 else 1080; build(); restartNote()
            }
        }
        DriveUi.setting(this, display, "Frame rate", if (prefs.fps == 30) "30 FPS · recommended" else "60 FPS · higher power use") {
            DriveUi.choose(this, "Frame rate", arrayOf("30 FPS — efficient", "60 FPS — experimental"), if (prefs.fps == 30) 0 else 1) {
                prefs.fps = if (it == 0) 30 else 60; build(); restartNote()
            }
        }
        DriveUi.setting(this, display, "Control size", when (prefs.dpi) { 160 -> "Compact"; 240 -> "Large"; else -> "Balanced" }) {
            val densities = intArrayOf(160, 200, 240)
            DriveUi.choose(this, "Control size", arrayOf("Compact", "Balanced", "Large"), densities.indexOf(prefs.dpi)) {
                prefs.dpi = densities[it]; build(); restartNote()
            }
        }
        DriveUi.switchRow(this, display, "Keep the display awake", "Only while Android Auto is open", prefs.keepScreenOn) { prefs.keepScreenOn = it; restartNote() }
        display.addView(DriveUi.text(this, "Landscape is used automatically. Display changes apply on the next Android Auto session.", 13f, p.muted))
        val sound = DriveUi.card(this, root)
        sound.addView(DriveUi.text(this, "Tesla audio", 18f, bold = true))
        DriveUi.switchRow(this, sound, "Tesla browser audio", "Send sound to the paired browser on the next Tesla projection session. Turn off to use Bluetooth.", prefs.browserAudio) { prefs.browserAudio = it }
        DriveUi.setting(this, sound, "Tesla audio", "Select this phone as Tesla's Phone/Bluetooth media source") { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        val hotspot = DriveUi.card(this, root)
        hotspot.addView(DriveUi.text(this, "Mobile Hotspot", 18f, bold = true))
        DriveUi.setting(this, hotspot, "Hotspot setup", "Android 14 uses Settings assistance; no extra helper app") { startActivity(HotspotAssistance.settingsIntent(this)) }
        DriveUi.setting(this, hotspot, "Optional hotspot automation", if (HotspotController.available(this)) "Settings assistance enabled" else "Approve Settings-only Accessibility assistance") { HotspotController.setup(this) }
        val appearance = DriveUi.card(this, root)
        appearance.addView(DriveUi.text(this, "Vehicle & Appearance", 18f, bold = true))
        DriveUi.setting(this, appearance, "Vehicle appearance", prefs.vehiclePaint.label) {
            VehicleAppearance.show(this, prefs) { build() }
        }
        DriveUi.setting(this, appearance, "Theme", prefs.theme.replaceFirstChar { it.uppercase() }) {
            val modes = arrayOf("system", "dark", "light")
            DriveUi.choose(this, "Theme", arrayOf("Follow phone", "Dark", "Light"), modes.indexOf(prefs.theme)) { prefs.theme = modes[it]; recreate() }
        }
        val sections = mapOf("connection" to connection, "phone" to display, "tesla" to sound, "hotspot" to hotspot, "appearance" to appearance)
        if (section in sections) sections.forEach { (key, card) -> card.visibility = if (key == section) android.view.View.VISIBLE else android.view.View.GONE }
        DriveUi.gap(this, root, 4)
        root.addView(DriveUi.text(this, "No Bluetooth scanning loop or network server runs in standby. The display, GPS, mobile data and hotspot still consume power when you use them.", 13f, p.muted))
        shell.show(root, PremiumUi.Tab.SETTINGS)
    }
    @SuppressLint("MissingPermission")
    private fun selectDevice() {
        if (!TeslaBluetoothMonitor.hasPermission(this)) {
            if (Build.VERSION.SDK_INT >= 31) requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 71)
            return
        }
        try {
            val devices = getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices
                ?.filter { it.type != BluetoothDevice.DEVICE_TYPE_LE }?.sortedBy { it.name.orEmpty().lowercase() }.orEmpty()
            if (devices.isEmpty()) { message("Pair with the Tesla's phone/audio Bluetooth first"); return }
            AlertDialog.Builder(this).setTitle("Your Tesla")
                .setItems(devices.map { "${it.name ?: "Paired device"} · ${it.address.takeLast(5)}" }.toTypedArray()) { _, index ->
                    NetworkControl.disableAutomation(this)
                    prefs.carAddress?.takeIf { it != devices[index].address }?.let { PhoneAutoLaunch.forget(this, it) }
                    prefs.selectCar(devices[index].address, devices[index].name ?: "Tesla")
                    build()
                }.setNegativeButton("Cancel", null).show()
        } catch (e: Exception) { message("Bluetooth unavailable: ${e.javaClass.simpleName}") }
    }
    private fun prepareAutomation() {
        pendingEnable = true
        if (prefs.carAddress == null) { message("Choose your Tesla first"); pendingEnable = false; build(); return }
        if (!TeslaBluetoothMonitor.hasPermission(this)) {
            if (Build.VERSION.SDK_INT >= 31) requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 71)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 72); return
        }
        if (!getSystemService(NotificationManager::class.java).areNotificationsEnabled()) {
            message("Enable notifications for connection status and actions that need your attention")
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)); return
        }
        prefs.automationEnabled = true; pendingEnable = false
        NetworkControl.resumeMonitoring(this)?.let(::message); build()
    }
    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, grants: IntArray) {
        super.onRequestPermissionsResult(code, permissions, grants)
        if (grants.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            if (pendingEnable) prepareAutomation() else if (code == 71) selectDevice()
        } else { pendingEnable = false; message("Permission was not granted; manual controls remain available") }
        build()
    }
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code == PhoneAutoLaunch.REQUEST) {
            message(if (PhoneAutoLaunch.associated(this)) "Companion device approved" else "Companion setup not completed")
            NetworkControl.settingsChanged(this); build()
        }
    }
    private fun restartNote() { message("Applies to the next Android Auto session") }
    private fun message(text: String) { Toast.makeText(this, text, Toast.LENGTH_LONG).show() }
    companion object { const val OPEN_HOTSPOT = "open_hotspot" }
}
