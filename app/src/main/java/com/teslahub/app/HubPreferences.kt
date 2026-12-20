package com.teslahub.app

import android.content.Context

class HubPreferences(context: Context) {
    private val contextForVersion = context.applicationContext
    private val store = context.getSharedPreferences("teslahub_settings", Context.MODE_PRIVATE)
    val carAddress: String? get() = store.getString("car_address", null)
    val carName: String get() = store.getString("car_name", "Selected Tesla") ?: "Selected Tesla"
    val savedVehicleName: String? get() = store.getString("car_name", null)
    var vehiclePaint: VehiclePaint
        get() = VehiclePaint.fromKey(store.getString("vehicle_paint", null))
        set(value) { store.edit().putString("vehicle_paint", value.key).apply() }
    var browserAudio: Boolean
        get() = store.getBoolean("tesla_browser_audio", false)
        set(value) { store.edit().putBoolean("tesla_browser_audio", value).apply() }
    var automationEnabled: Boolean
        get() = store.getBoolean("automation_enabled", false)
        set(value) { store.edit().putBoolean("automation_enabled", value).apply(); publish() }
    var graceSeconds: Int
        get() = store.getInt("grace_seconds", 60).coerceIn(10, 600)
        set(value) { require(value in 10..600); store.edit().putInt("grace_seconds", value).apply(); publish() }
    var stopOnDisconnect: Boolean
        get() = store.getBoolean("stop_on_disconnect", true)
        set(value) { store.edit().putBoolean("stop_on_disconnect", value).apply(); publish() }

    // The old phone auto-start consent does not authorize starting a browser server.
    init {
        if (store.contains("android_auto_enabled") || store.contains("hotspot_enabled")) {
            val migration = store.edit().remove("android_auto_enabled").remove("hotspot_enabled")
            if (!store.contains("autoHotspotEnabled")) {
                migration.putBoolean("autoHotspotEnabled", store.getBoolean("hotspot_enabled", false))
            }
            migration.apply()
        }
    }
    var autoTeslaAndroidAutoEnabled: Boolean
        get() = store.getBoolean("autoTeslaAndroidAutoEnabled", false)
        set(value) { store.edit().putBoolean("autoTeslaAndroidAutoEnabled", value).apply() }
    var autoHotspotEnabled: Boolean
        get() = store.getBoolean("autoHotspotEnabled", false)
        set(value) { store.edit().putBoolean("autoHotspotEnabled", value).apply() }
    var resumeAfterBoot: Boolean
        get() = store.getBoolean("resume_after_boot", true)
        set(value) { store.edit().putBoolean("resume_after_boot", value).apply() }
    var resolution: Int
        get() = store.getInt("phone_resolution", 720).takeIf { it == 720 || it == 1080 } ?: 720
        set(value) { require(value == 720 || value == 1080); store.edit().putInt("phone_resolution", value).apply() }
    var fps: Int
        get() = store.getInt("phone_fps", 30).takeIf { it == 30 || it == 60 } ?: 30
        set(value) { require(value == 30 || value == 60); store.edit().putInt("phone_fps", value).apply() }
    var dpi: Int
        get() = store.getInt("phone_dpi", 200).takeIf { it in listOf(160, 200, 240) } ?: 200
        set(value) { require(value in listOf(160, 200, 240)); store.edit().putInt("phone_dpi", value).apply() }
    var theme: String
        get() = store.getString("theme", "dark")?.takeIf { it in listOf("system", "dark", "light") } ?: "dark"
        set(value) { require(value in listOf("system", "dark", "light")); store.edit().putString("theme", value).apply() }
    var keepScreenOn: Boolean
        get() = store.getBoolean("phone_keep_screen_on", true)
        set(value) { store.edit().putBoolean("phone_keep_screen_on", value).apply() }
    var hotspotAutomationApproved: Boolean
        get() = store.getBoolean("hotspot_accessibility_approved", false)
        set(value) { store.edit().putBoolean("hotspot_accessibility_approved", value).apply() }
    var automaticHotspotOwned: Boolean
        get() = store.getBoolean("automatic_hotspot_owned", false)
        set(value) { store.edit().putBoolean("automatic_hotspot_owned", value).apply() }
    var headunitAssistanceApproved: Boolean
        get() = store.getBoolean("headunit_assistance_approved", false)
        set(value) { store.edit().putBoolean("headunit_assistance_approved", value).apply() }
    var manageHeadunitServer: Boolean
        get() = store.getBoolean("manage_headunit_server", false)
        set(value) { store.edit().putBoolean("manage_headunit_server", value).apply() }
    // Persist ownership so an interrupted session can clean up after the next unlock.
    var headunitServerOwned: Boolean
        get() = store.getBoolean("headunit_server_owned", false)
        set(value) { store.edit().putBoolean("headunit_server_owned", value).apply() }
    var headunitServerAutomatic: Boolean
        get() = store.getBoolean("headunit_server_automatic", false)
        set(value) { store.edit().putBoolean("headunit_server_automatic", value).apply() }

    private val bootCount get() = android.provider.Settings.Global.getInt(
        contextForVersion.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)

    fun restoreConnection(): ConnectionSession {
        val boot = bootCount
        if (boot < 0 || store.getInt("trip_boot", -1) != boot) {
            clearManualStops()
            return ConnectionSession(activeAtRestore = automaticHotspotOwned).also(::saveConnection)
        }
        return ConnectionSession(store.getBoolean("trip_active", false),
            store.getLong("trip_disconnect", -1).takeIf { it >= 0 })
    }
    fun saveConnection(session: ConnectionSession) {
        store.edit().putInt("trip_boot", bootCount).putBoolean("trip_active", session.active)
            .putLong("trip_disconnect", session.disconnectedAt ?: -1).apply()
    }
    fun suppressed(action: DriveActionGate.Action) = store.getBoolean("stop_until_disconnect_${action.name}", false)
    fun suppress(action: DriveActionGate.Action) {
        store.edit().putBoolean("stop_until_disconnect_${action.name}", true).apply()
    }
    fun clearManualStops() {
        val changes = store.edit()
        DriveActionGate.Action.entries.forEach { changes.remove("stop_until_disconnect_${it.name}") }
        changes.apply()
    }
    fun selectCar(address: String, name: String) {
        clearManualStops()
        saveConnection(ConnectionSession())
        // Changing the target requires enabling automation again for that new device.
        store.edit().putString("car_address", address).putString("car_name", name.take(80))
            .putBoolean("automation_enabled", false).apply()
        publish()
    }

    fun publish() {
        HubRuntime.automationEnabled = automationEnabled
        HubRuntime.hotspotStrategy = if (hotspotAutomationApproved) "Opt-in hotspot Settings assistance" else "System tethering settings"
        HubRuntime.carSelected = carAddress != null
        HubRuntime.disconnectGraceSeconds = graceSeconds
        HubRuntime.stopOnDisconnect = stopOnDisconnect
        HubRuntime.appVersion = AppInfo.version(contextForVersion)
    }
}
